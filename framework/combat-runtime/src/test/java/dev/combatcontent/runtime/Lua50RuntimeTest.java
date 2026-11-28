package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class Lua50RuntimeTest {
    @Test void originalVmExecutesClosuresTablesAndHostCommandsWithPersistentState() {
        try (var lua = new Lua50Runtime((name,args) -> args.getFirst())) {
            lua.global("observe",new Lua50Runtime.Function("observe"));
            lua.load("fixture",("local state={count=0}; function Tick(actor) "
                    + "state.count=state.count+1; local sum=0; for k,v in pairs(actor) do sum=sum+v end; "
                    + "return observe({value=sum+state.count,version=_VERSION}) end").getBytes(StandardCharsets.UTF_8));
            var first=(Map<?,?>)lua.invoke("Tick",List.of(Map.of("a",2,"b",3)));
            assertEquals(6d,first.get("value"));assertEquals("Lua 5.0.3",first.get("version"));
            var second=(Map<?,?>)lua.invoke("Tick",List.of(Map.of("a",2)));
            assertEquals(4d,second.get("value"));
        }
    }
    @Test void brokenCodeAndUnboundedDecisionsFailWithoutLeavingAReusableFaultedStack() {
        try (var lua = new Lua50Runtime((name,args) -> null)) {
            assertThrows(IllegalStateException.class,()->lua.load("bad", "function".getBytes(StandardCharsets.UTF_8)));
            lua.load("loop", "function Loop() while true do end end;function Ok() return 7 end".getBytes(StandardCharsets.UTF_8));
            assertThrows(IllegalStateException.class,()->lua.invoke("Loop",List.of()));
            assertEquals(7d,lua.invoke("Ok",List.of()));
        }
    }
    @Test void byteStringsAndMultipleReturnValuesKeepTheirNativeMeaning() {
        try (var lua = new Lua50Runtime((name,args) -> new Lua50Runtime.Results(
                java.util.Arrays.asList(args.getFirst(),null,7)))) {
            lua.global("values",new Lua50Runtime.Function("values"));
            lua.load("strings",("function Values(x) local a,b,c=values(x); return {a=a,b=b,c=c,len=string.len(a)} end; "
                    + "function Raw() return string.char(189,240,0,255) end").getBytes(StandardCharsets.UTF_8));
            String input="头部\u0000😀";
            var result=(Map<?,?>)lua.invoke("Values",List.of(input));
            assertEquals(input,result.get("a"));assertEquals(7d,result.get("c"));
            assertEquals((double)input.getBytes(StandardCharsets.UTF_8).length,result.get("len"));
            byte[] raw={(byte)189,(byte)240,0,(byte)255};
            assertArrayEquals(raw,((Lua50Runtime.Bytes)lua.invoke("Raw",List.of())).value());
            var echoed=(Map<?,?>)lua.invoke("Values",List.of(new Lua50Runtime.Bytes(raw)));
            assertArrayEquals(raw,((Lua50Runtime.Bytes)echoed.get("a")).value());
        }
    }
    @Test void hostFaultsAndCyclicMarshallingFailInsideProtectedCalls() {
        var expected=new IllegalArgumentException("missing action consumer");
        try(var lua=new Lua50Runtime((name,args)->{throw expected;})) {
            lua.global("fault",new Lua50Runtime.Function("fault"));
            lua.load("bounds",("function Bad() return fault() end;function Cycle() local a={};a.self=a;return a end;"
                    +"function Ok() return 1 end").getBytes(StandardCharsets.UTF_8));
            assertSame(expected,assertThrows(IllegalArgumentException.class,()->lua.invoke("Bad",List.of())));
            assertThrows(IllegalStateException.class,()->lua.invoke("Cycle",List.of()));
            assertThrows(IllegalStateException.class,()->lua.global("unsupported",new Object()));
            assertEquals(1d,lua.invoke("Ok",List.of()));
        }
    }
}
