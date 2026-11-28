package dev.capsulearena.client.camera;

import com.google.gson.JsonElement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fail-closed Lua 5.0 execution spine for attributed cinematic camera programs. */
public final class SourceSpecialCameraScriptVm {
    private static final int RK_CONSTANT = 250;
    private final Map<String, Object> globals = new HashMap<>();

    public interface Runtime {
        Object actor();
        default Object loadGlobal(String name) { return Unresolved.INSTANCE; }
        /** One CRT rand() draw (0..32767) from the script's random stream; immediate scripts only. */
        default int luaRand() { throw new IllegalStateException("math.random needs the script's random stream"); }
        Object callGlobal(String name, List<Object> arguments);
        default Object callGlobalAt(int pc,String name,List<Object> arguments) {
            return callGlobal(name,arguments);
        }
        Object callMethod(Object receiver, String name, List<Object> arguments);
        default Object callMethodAt(int pc, Object receiver, String name, List<Object> arguments) {
            return callMethod(receiver, name, arguments);
        }
    }

    public Result execute(SourceSpecialCameraRegistry.RoleProfile program,
                          Runtime runtime,
                          SourceSpecialCameraStateMachine camera,
                          SourceSpecialCameraCommandAdapter.ChoiceResolver choices,
                          float assailantTargetYawRadians,
                          int instructionBudget) {
        if (program == null || runtime == null || camera == null || choices == null
                || instructionBudget <= 0) {
            throw new IllegalArgumentException("invalid source camera VM invocation");
        }
        return executeBytecode(new BytecodeProgram(program.constantPool(),program.codeWords(),
                program.parameterCount(),program.maxStackSize()), program.calls(), runtime,
                camera,choices,assailantTargetYawRadians,instructionBudget);
    }

    /** Same Lua 5.0 interpreter, without a camera registry or cinematic controller.
     * All scene methods/factories belong to the supplied immediate runtime. */
    public Result executeImmediate(BytecodeProgram program, Runtime runtime, int instructionBudget) {
        if(program==null || runtime==null || program.parameterCount()!=1
                || program.maxStackSize()<1 || instructionBudget<=0)
            throw new IllegalArgumentException("invalid immediate source Lua invocation");
        return executeBytecode(program,List.of(),runtime,null,IMMEDIATE_CHOICES,0,instructionBudget);
    }

    private Result executeBytecode(BytecodeProgram program,
                          List<SourceSpecialCameraRegistry.CameraCall> calls,
                          Runtime runtime, SourceSpecialCameraStateMachine camera,
                          SourceSpecialCameraCommandAdapter.ChoiceResolver choices,
                          float assailantTargetYawRadians, int instructionBudget) {
        Object[] registers = new Object[program.maxStackSize()];
        registers[0] = runtime.actor();
        int pc = 0, top = program.parameterCount(), executed = 0;
        List<Integer> cameraPcs = new ArrayList<>();
        List<CameraInvocation> cameraInvocations = new ArrayList<>();
        Map<Integer, SourceSpecialCameraRegistry.CameraCall> cameraCalls = new HashMap<>();
        for (var call : calls) cameraCalls.put(call.pc(), call);

        while (pc >= 0 && pc < program.codeWords().size()) {
            if (++executed > instructionBudget) {
                throw new IllegalStateException("source camera Lua instruction budget exceeded");
            }
            int currentPc = pc;
            int raw = (int) (long) program.codeWords().get(pc);
            int opcode = raw & 0x3f;
            int a = (raw >>> 24) & 0xff;
            int b = (raw >>> 15) & 0x1ff;
            int c = (raw >>> 6) & 0x1ff;
            int bx = (raw >>> 6) & 0x3ffff;
            int sbx = bx - 0x1ffff;
            pc++;
            switch (opcode) {
                case 0 -> registers[a] = registers[b]; // MOVE
                case 1 -> registers[a] = constant(program, bx); // LOADK
                case 2 -> { // LOADBOOL
                    registers[a] = b != 0;
                    if (c != 0) pc++;
                }
                case 3 -> { // LOADNIL
                    for (int register = a; register <= b; register++) registers[register] = null;
                }
                case 5 -> { // GETGLOBAL
                    String name = stringConstant(program, bx);
                    Object value = globals.containsKey(name) ? globals.get(name)
                            : runtime.loadGlobal(name);
                    if (value == Unresolved.INSTANCE) {
                        value = "math".equals(name) ? MathTable.INSTANCE
                                : new GlobalSymbol(name);
                    }
                    registers[a] = value;
                }
                case 6 -> registers[a] = tableGet(registers[b], rk(program, registers, c));
                case 7 -> globals.put(stringConstant(program, bx), registers[a]);
                case 9 -> tableSet(registers[a], rk(program, registers, b),
                        rk(program, registers, c));
                case 10 -> registers[a] = new LinkedHashMap<>();
                case 11 -> { // SELF
                    Object receiver = registers[b];
                    if(receiver instanceof GlobalSymbol global
                            && runtime.loadGlobal(global.name())==Unresolved.INSTANCE) {
                        throw new IllegalStateException("source camera Lua nil global receiver "
                                +global.name()+" pc="+currentPc);
                    }
                    registers[a + 1] = receiver;
                    registers[a] = new MethodSymbol(String.valueOf(rk(program, registers, c)));
                }
                case 12 -> registers[a] = add(rk(program, registers, b),
                        rk(program, registers, c));
                case 13 -> registers[a] = subtract(rk(program, registers, b),
                        rk(program, registers, c));
                case 14 -> registers[a] = multiply(rk(program, registers, b),
                        rk(program, registers, c));
                case 15 -> registers[a] = x87Single(number(rk(program, registers, b)),
                        number(rk(program, registers, c)), '/');
                case 17 -> registers[a] = negate(registers[b]);
                case 20 -> pc += sbx; // JMP
                case 21 -> { if (equal(rk(program, registers, b), rk(program, registers, c)) != (a != 0)) pc++; }
                case 22 -> { if ((number(rk(program, registers, b)) < number(rk(program, registers, c))) != (a != 0)) pc++; }
                case 23 -> { if ((number(rk(program, registers, b)) <= number(rk(program, registers, c))) != (a != 0)) pc++; }
                case 24 -> { // TEST
                    Object value = registers[b];
                    if (truthy(value) == (c != 0)) registers[a] = value;
                    else pc++;
                }
                case 25 -> { // CALL
                    int argumentEnd = b == 0 ? top : a + b;
                    List<Object> arguments = new ArrayList<>();
                    for (int register = a + 1; register < argumentEnd; register++) {
                        arguments.add(registers[register]);
                    }
                    Object target = registers[a];
                    Object result;
                    if (target instanceof MethodSymbol method) {
                        if (arguments.isEmpty()) throw new IllegalStateException("source camera method receiver missing");
                        Object receiver = arguments.remove(0);
                        var cameraCall = cameraCalls.get(currentPc);
                        if (cameraCall != null) {
                            if (!cameraCall.api().equals(method.name())) {
                                throw new IllegalStateException("source camera PC/API drift");
                            }
                            cameraInvocations.add(applyCamera(method.name(), arguments, camera,
                                    assailantTargetYawRadians,currentPc));
                            cameraPcs.add(currentPc); result = null;
                        } else {
                            result = runtime.callMethodAt(currentPc, receiver, method.name(), arguments);
                        }
                    } else if (target instanceof GlobalSymbol global) {
                        result = callGlobal(global.name(), arguments, runtime,
                                choices, currentPc);
                    } else {
                        throw new IllegalStateException("source camera Lua target is not callable pc=" + currentPc);
                    }
                    List<Object> results = result instanceof Results many
                            ? many.values() : result == null ? List.of() : List.of(result);
                    if (c == 0) {
                        for (int index = 0; index < results.size(); index++) {
                            registers[a + index] = results.get(index);
                        }
                        top = a + results.size();
                    } else {
                        int wanted = c - 1;
                        for (int index = 0; index < wanted; index++) {
                            registers[a + index] = index < results.size()
                                    ? results.get(index) : null;
                        }
                        top = a + wanted;
                    }
                }
                case 27 -> { return new Result(executed, currentPc, cameraPcs,
                        cameraInvocations, true,
                        (b == 0 ? top > a : b > 1) ? registers[a] : null); }
                case 28 -> { // FORLOOP
                    double step = number(registers[a + 2]);
                    double index = x87Single(number(registers[a]), step, '+');
                    registers[a] = index;
                    double limit = number(registers[a + 1]);
                    if ((step > 0 && index <= limit) || (step <= 0 && index >= limit)) {
                        registers[a + 3] = index; pc += sbx;
                    }
                }
                case 29 -> { // TFORLOOP (Lua 5.0 lvm.c): call the iterator with state and control
                    int variables = c + 1;
                    if (!(registers[a] instanceof GlobalSymbol iterator))
                        throw new IllegalStateException("source Lua generic-for iterator is not callable pc=" + currentPc);
                    Object result = callGlobal(iterator.name(), java.util.Arrays.asList(registers[a + 1], registers[a + 2]),
                            runtime, choices, currentPc);
                    List<Object> values = result instanceof Results many ? many.values()
                            : result == null ? List.of() : List.of(result);
                    for (int index = 0; index < variables; index++)
                        registers[a + 2 + index] = index < values.size() ? values.get(index) : null;
                    if (registers[a + 2] == null) pc++; // skip the JMP back: the loop ends
                    else {
                        int jump = (int) (long) program.codeWords().get(pc);
                        pc += 1 + (((jump >>> 6) & 0x3ffff) - 0x1ffff);
                    }
                }
                case 30 -> { // TFORPREP (Lua 5.0 lvm.c)
                    // A plain table iterates with next, whose order is the C hash order: not recovered.
                    if (registers[a] instanceof Map<?, ?>)
                        throw new IllegalStateException("source Lua generic-for over a table needs next pc=" + currentPc);
                    pc += sbx;
                }
                case 31 -> { // SETLIST (Lua 5.0 lvm.c, LFIELDS_PER_FLUSH = 32)
                    int count = (bx & 31) + 1;
                    int base = bx & ~31;
                    for (int item = 1; item <= count; item++)
                        tableSet(registers[a], (double) (base + item), registers[a + item]);
                }
                default -> throw new IllegalStateException(
                        "unsupported source camera Lua opcode=" + opcode + " pc=" + currentPc);
            }
        }
        return new Result(executed, pc, cameraPcs,cameraInvocations,false,null);
    }

    private static final SourceSpecialCameraCommandAdapter.ChoiceResolver IMMEDIATE_CHOICES=(identity,count)->{
        throw new IllegalStateException("undeclared immediate Lua random domain "+identity);
    };

    /** Lua 5.0 math.random as original client 0x00A70000 runs it: one rand() draw first, r =
     * (rand()%32767)/32767.0, then r, floor(r*u)+1 or floor(r*(u-l+1))+l with arguments
     * truncated to integers (0x00C7BFE0). The fdiv and fmul run on x87 with 24-bit precision:
     * the device is created without FPU_PRESERVE on the game-loop thread and nothing restores
     * the control word, so both round like single-precision operations; floor and the integer
     * steps are exact. (A runtime control-word readback is still open.) */
    static double luaMathRandom(int raw,List<Object> arguments) {
        float r=(float)(raw%32767)/32767f;
        switch(arguments.size()) {
            case 0 -> {return r;}
            case 1 -> {
                int u=(int)number(arguments.get(0));
                if(u<1)throw new IllegalStateException("source math.random interval is empty");
                return Math.floor((float)u*r)+1;
            }
            case 2 -> {
                int l=(int)number(arguments.get(0)),u=(int)number(arguments.get(1));
                if(l>u)throw new IllegalStateException("source math.random interval is empty");
                return Math.floor((float)(u-l+1)*r)+l;
            }
            default -> throw new IllegalStateException("source math.random wrong number of arguments");
        }
    }

    private static Object callGlobal(String name, List<Object> arguments,
                                     Runtime runtime,
                                     SourceSpecialCameraCommandAdapter.ChoiceResolver choices,
                                     int pc) {
        if ("vector3".equals(name)) {
            requireArguments(name, arguments, 3);
            return new VectorValue((float) number(arguments.get(0)),
                    (float) number(arguments.get(1)), (float) number(arguments.get(2)));
        }
        if ("ipairs".equals(name)) { // Lua 5.0 lbaselib luaB_ipairs
            if (arguments.isEmpty() || !(arguments.getFirst() instanceof Map<?, ?> table))
                throw new IllegalStateException("source ipairs needs a table");
            if (arguments.size() == 1) return new Results(List.of(new GlobalSymbol("ipairs"), table, 0.0));
            double next = number(arguments.get(1)) + 1;
            Object value = table.get(next);
            return value == null ? new Results(List.of()) : new Results(List.of(next, value));
        }
        if ("math.random".equals(name) && choices == IMMEDIATE_CHOICES) {
            return luaMathRandom(runtime.luaRand(), arguments);
        }
        if ("math.random".equals(name)) {
            if (arguments.size() < 1 || arguments.size() > 2) {
                throw new IllegalStateException("source math.random signature drift");
            }
            int lower = arguments.size() == 1 ? 1 : (int) number(arguments.get(0));
            int upper = (int) number(arguments.get(arguments.size() - 1));
            int count = upper - lower + 1;
            int selected = choices.select("math.random@pc" + pc, count);
            if (count <= 0 || selected < 0 || selected >= count) {
                throw new IllegalArgumentException("source math.random choice out of range");
            }
            return (double) (lower + selected);
        }
        return runtime.callGlobalAt(pc,name,arguments);
    }

    private static CameraInvocation applyCamera(String api, List<Object> arguments,
                                    SourceSpecialCameraStateMachine camera,
                                    float yaw,int pc) {
        float x=0,y=0,z=0,a=0,b=0;
        if(!arguments.isEmpty()&&arguments.getFirst() instanceof VectorValue vector) {
            x=vector.x();y=vector.y();z=vector.z();
            if(arguments.size()>1)a=(float)number(arguments.get(1));
        } else if(!arguments.isEmpty()) {
            a=(float)number(arguments.get(0));
            if(arguments.size()>1)b=(float)number(arguments.get(1));
        }
        switch (api) {
            case "SetCameraPos" -> camera.setCameraPos(vector(arguments.get(0)));
            case "SetCameraPosEx" -> camera.setCameraPosEx(vector(arguments.get(0)),
                    arguments.size() > 1 ? (float) number(arguments.get(1)) : 0.0f);
            case "SetDestOffsetPos" -> camera.setDestOffsetPos(vector(arguments.get(0)));
            case "SetCameraRotate" -> camera.setCameraRotate(
                    (float) number(arguments.get(0)), (float) number(arguments.get(1)));
            case "SetCameraNormal" -> camera.setCameraNormal((float) number(arguments.get(0)));
            case "SetAssailantLookAtRotate" -> camera.setAssailantLookAtRotate(yaw);
            default -> throw new IllegalStateException("unsupported source camera API " + api);
        }
        return new CameraInvocation(pc,api,arguments.size(),x,y,z,a,b);
    }

    private static SourceSpecialCameraStateMachine.Vector vector(Object value) {
        if (!(value instanceof VectorValue vector)) {
            throw new IllegalStateException("source camera runtime vector missing");
        }
        return new SourceSpecialCameraStateMachine.Vector(vector.x(), vector.y(), vector.z());
    }

    private static Object tableGet(Object table, Object key) {
        if (table == MathTable.INSTANCE && "random".equals(key)) {
            return new GlobalSymbol("math.random");
        }
        if (table instanceof VectorValue vector && key instanceof String field) {
            return switch (field) {
                case "x" -> (double) vector.x();
                case "y" -> (double) vector.y();
                case "z" -> (double) vector.z();
                default -> throw new IllegalStateException(
                        "unsupported source vector field " + field);
            };
        }
        if (table instanceof Map<?, ?> map) return map.get(key);
        throw new IllegalStateException("unsupported source camera Lua table read");
    }
    @SuppressWarnings("unchecked")
    private static void tableSet(Object table, Object key, Object value) {
        if (table instanceof VectorValue vector && key instanceof String field) {
            float scalar = (float) number(value);
            switch (field) {
                case "x" -> vector.x = scalar;
                case "y" -> vector.y = scalar;
                case "z" -> vector.z = scalar;
                default -> throw new IllegalStateException(
                        "unsupported source vector field " + field);
            }
            return;
        }
        if (!(table instanceof Map<?, ?> map)) {
            throw new IllegalStateException("unsupported source camera Lua table write");
        }
        ((Map<Object, Object>) map).put(key, value);
    }
    private static Object rk(BytecodeProgram program,
                             Object[] registers, int operand) {
        return operand < RK_CONSTANT ? registers[operand]
                : constant(program, operand - RK_CONSTANT);
    }
    private static Object constant(BytecodeProgram program, int index) {
        if (index < 0 || index >= program.constantPool().size()) {
            throw new IllegalStateException("source camera Lua constant out of range");
        }
        JsonElement value = program.constantPool().get(index);
        if (value == null || value.isJsonNull()) return null;
        if (value.isJsonPrimitive()) {
            var primitive = value.getAsJsonPrimitive();
            if (primitive.isBoolean()) return primitive.getAsBoolean();
            if (primitive.isNumber()) return primitive.getAsDouble();
            if (primitive.isString()) return primitive.getAsString();
        }
        throw new IllegalStateException("unsupported source camera Lua constant type");
    }
    private static String stringConstant(BytecodeProgram program, int index) {
        Object value = constant(program, index);
        if (!(value instanceof String string)) {
            throw new IllegalStateException("source camera Lua string constant missing");
        }
        return string;
    }
    private static double number(Object value) {
        if (value instanceof Number number) return number.doubleValue();
        if (value instanceof String string) return Double.parseDouble(string);
        throw new IllegalStateException("source camera Lua numeric value missing " + value);
    }
    private static Object add(Object left, Object right) {
        if (left instanceof VectorValue a && right instanceof VectorValue b) {
            return new VectorValue(a.x() + b.x(), a.y() + b.y(), a.z() + b.z());
        }
        return x87Single(number(left), number(right), '+');
    }
    private static Object subtract(Object left, Object right) {
        if (left instanceof VectorValue a && right instanceof VectorValue b) {
            return new VectorValue(a.x() - b.x(), a.y() - b.y(), a.z() - b.z());
        }
        return x87Single(number(left), number(right), '-');
    }
    private static Object multiply(Object left, Object right) {
        if (left instanceof VectorValue vector) {
            double scalar = number(right);
            return new VectorValue((float) (vector.x() * scalar),
                    (float) (vector.y() * scalar), (float) (vector.z() * scalar));
        }
        if (right instanceof VectorValue vector) return multiply(vector, left);
        return x87Single(number(left), number(right), '*');
    }

    /**
     * One scalar Lua 5.0 arithmetic operation as the original game thread computes it. The
     * device is created on that thread without D3DCREATE_FPU_PRESERVE, so Direct3D 9 leaves
     * the x87 precision control at 24 bits, and no module the client loads changes it for
     * good (the D3DX effect code saves and restores it). FADD/FSUB/FMUL/FDIV then round
     * the exact result once to a 24-bit significand (nearest, ties to even); the value is
     * stored back into the double Lua number, so the exponent keeps the double range.
     * Precision control does not apply to negation or comparisons. Zero, infinite and NaN
     * results take the IEEE result of the double operation (signed zeros included).
     */
    static double x87Single(double left, double right, char op) {
        double ieee = switch (op) {
            case '+' -> left + right;
            case '-' -> left - right;
            case '*' -> left * right;
            case '/' -> left / right;
            default -> throw new IllegalArgumentException("operation " + op);
        };
        if (ieee == 0.0 || !Double.isFinite(ieee) || !Double.isFinite(left) || !Double.isFinite(right)) return ieee;
        var a = new java.math.BigDecimal(left);
        var b = new java.math.BigDecimal(right);
        java.math.BigDecimal exact = switch (op) {
            case '+' -> a.add(b);
            case '-' -> a.subtract(b);
            case '*' -> a.multiply(b);
            default -> a.divide(b, new java.math.MathContext(80, java.math.RoundingMode.HALF_EVEN));
        };
        if (exact.signum() == 0) return ieee;
        return roundToSingleSignificand(exact);
    }

    private static double roundToSingleSignificand(java.math.BigDecimal value) {
        int sign = value.signum();
        java.math.BigDecimal magnitude = value.abs();
        int exponent = Math.getExponent(magnitude.doubleValue());
        while (magnitude.compareTo(powerOfTwo(exponent)) < 0) exponent--;
        while (magnitude.compareTo(powerOfTwo(exponent + 1)) >= 0) exponent++;
        java.math.BigInteger significand = magnitude.multiply(powerOfTwo(23 - exponent))
                .setScale(0, java.math.RoundingMode.HALF_EVEN).toBigIntegerExact();
        return sign * Math.scalb(significand.doubleValue(), exponent - 23);
    }

    private static java.math.BigDecimal powerOfTwo(int exponent) {
        return exponent >= 0 ? new java.math.BigDecimal(java.math.BigInteger.ONE.shiftLeft(exponent))
                : java.math.BigDecimal.ONE.divide(new java.math.BigDecimal(java.math.BigInteger.ONE.shiftLeft(-exponent)));
    }
    private static Object negate(Object value) {
        if (value instanceof VectorValue vector) {
            return new VectorValue(-vector.x(), -vector.y(), -vector.z());
        }
        return -number(value);
    }
    private static boolean equal(Object left, Object right) {
        if (left instanceof Number && right instanceof Number) {
            return Double.compare(number(left), number(right)) == 0;
        }
        return java.util.Objects.equals(left, right);
    }
    private static boolean truthy(Object value) { return value != null && !Boolean.FALSE.equals(value); }
    private static void requireArguments(String name, List<Object> values, int count) {
        if (values.size() != count) throw new IllegalStateException(name + " signature drift");
    }

    public record BytecodeProgram(List<JsonElement> constantPool,List<Long> codeWords,
                                  int parameterCount,int maxStackSize) {}
    public record Result(int executedInstructions, int lastPc,
                         List<Integer> cameraCallPcs,
                         List<CameraInvocation> cameraInvocations,
                         boolean returned, Object returnValue) {}
    public record CameraInvocation(int pc,String api,int argumentCount,
                                   float x,float y,float z,float a,float b) {}
    public record Results(List<Object> values) {}
    private record GlobalSymbol(String name) {}
    private record MethodSymbol(String name) {}
    public static final class VectorValue {
        private float x, y, z;
        public VectorValue(float x, float y, float z) {
            this.x = x; this.y = y; this.z = z;
        }
        public float x() { return x; }
        public float y() { return y; }
        public float z() { return z; }
        public VectorValue set(float x,float y,float z) {this.x=x;this.y=y;this.z=z;return this;}
    }
    private enum MathTable { INSTANCE }
    private enum Unresolved { INSTANCE }
}
