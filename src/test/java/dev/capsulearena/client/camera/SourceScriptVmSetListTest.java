package dev.capsulearena.client.camera;

import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Lua 5.0 SETLIST: R(A)[Bx - Bx%32 + i] := R(A+i) for i in 1..Bx%32+1 (lvm.c). */
class SourceScriptVmSetListTest {
    private static long op(int opcode, int a, int b, int c) {
        return (opcode & 0x3fL) | ((long) (c & 0x1ff) << 6) | ((long) (b & 0x1ff) << 15) | ((long) (a & 0xff) << 24);
    }
    private static long opBx(int opcode, int a, int bx) {
        return (opcode & 0x3fL) | ((long) (bx & 0x3ffff) << 6) | ((long) (a & 0xff) << 24);
    }

    private static Object run(double index) {
        // function(actor) local t = {10, 20}; return t[index] end
        var program = new SourceSpecialCameraScriptVm.BytecodeProgram(
                List.of(new JsonPrimitive(10), new JsonPrimitive(20), new JsonPrimitive(index)),
                List.of(op(10, 1, 0, 0),            // NEWTABLE R1
                        opBx(1, 2, 0),              // LOADK R2 10
                        opBx(1, 3, 1),              // LOADK R3 20
                        opBx(31, 1, 1),             // SETLIST R1, two items from key 1
                        op(6, 4, 1, 250 + 2),       // GETTABLE R4 R1 K2
                        op(27, 4, 2, 0)),           // RETURN R4
                1, 5);
        var runtime = new SourceSpecialCameraScriptVm.Runtime() {
            public Object actor() { return null; }
            public Object callGlobal(String name, List<Object> arguments) { throw new IllegalStateException(name); }
            public Object callMethod(Object receiver, String name, List<Object> arguments) { throw new IllegalStateException(name); }
        };
        var result = new SourceSpecialCameraScriptVm().executeImmediate(program, runtime, 64);
        assertTrue(result.returned());
        return result.returnValue();
    }

    /** function(actor) local t = {10, 20}; local s = 0; for i, v in ipairs(t) do s = s + v end; return s end */
    @Test void ipairsGenericForVisitsEachListItemThenStops() {
        int bias = 0x1ffff;
        var program = new SourceSpecialCameraScriptVm.BytecodeProgram(
                List.of(new JsonPrimitive(10), new JsonPrimitive(20), new JsonPrimitive(0), new JsonPrimitive("ipairs")),
                List.of(op(10, 1, 0, 0),            // 0 NEWTABLE R1
                        opBx(1, 2, 0),              // 1 LOADK R2 10
                        opBx(1, 3, 1),              // 2 LOADK R3 20
                        opBx(31, 1, 1),             // 3 SETLIST R1, two items
                        opBx(1, 2, 2),              // 4 LOADK R2 0 (s)
                        opBx(5, 3, 3),              // 5 GETGLOBAL R3 ipairs
                        op(0, 4, 1, 0),             // 6 MOVE R4 R1
                        op(25, 3, 2, 4),            // 7 CALL R3 (1 argument, 3 results)
                        opBx(30, 3, bias + 1),      // 8 TFORPREP R3 -> 10
                        op(12, 2, 2, 6),            // 9 ADD R2 R2 R6 (s = s + v)
                        op(29, 3, 0, 1),            // 10 TFORLOOP R3, two variables
                        opBx(20, 0, bias - 3),      // 11 JMP -> 9
                        op(27, 2, 2, 0)),           // 12 RETURN R2
                1, 7);
        var runtime = new SourceSpecialCameraScriptVm.Runtime() {
            public Object actor() { return null; }
            public Object callGlobal(String name, List<Object> arguments) { throw new IllegalStateException(name); }
            public Object callMethod(Object receiver, String name, List<Object> arguments) { throw new IllegalStateException(name); }
        };
        var result = new SourceSpecialCameraScriptVm().executeImmediate(program, runtime, 64);
        assertTrue(result.returned());
        assertEquals(30.0, result.returnValue());
    }

    @Test void tableConstructorItemsLandOnKeysFromOne() {
        assertEquals(10.0, run(1));
        assertEquals(20.0, run(2));
        assertNull(run(3));
    }
}
