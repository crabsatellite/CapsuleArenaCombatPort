package dev.capsulearena.hud;

import com.google.gson.JsonParser;
import dev.capsulearena.data.HudPersona;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PersonaHudRuntimeTest {
    private static final String SPRITES;
    static {
        StringBuilder s = new StringBuilder();
        String[] ids = {"a", "b", "c", "d", "e", "f", "g", "h", "t0", "t1", "s0", "s1", "s2", "p", "q",
                "digit_0", "digit_1", "digit_2", "digit_3", "digit_4", "digit_5", "digit_6", "digit_7", "digit_8", "digit_9", "digit_comma"};
        for (int i = 0; i < ids.length; i++) s.append(i == 0 ? "" : ",").append('"').append(ids[i]).append("\":[").append(i * 10).append(",0,10,10]");
        SPRITES = s.toString();
    }

    private static HudPersona persona(String rules) {
        String json = "{\"hudPersona\":{\"atlas\":\"90299\",\"width\":512,\"height\":16,\"scale\":0.5,\"sprites\":{" + SPRITES + "},"
                + "\"digits\":{\"0\":\"digit_0\",\"1\":\"digit_1\",\"2\":\"digit_2\",\"3\":\"digit_3\",\"4\":\"digit_4\",\"5\":\"digit_5\","
                + "\"6\":\"digit_6\",\"7\":\"digit_7\",\"8\":\"digit_8\",\"9\":\"digit_9\",\",\":\"digit_comma\"},"
                + "\"places\":{\"popup\":{\"anchor\":\"CENTER\",\"x\":512,\"y\":200,\"center\":true},\"kill\":{\"anchor\":\"CENTER\",\"x\":512,\"y\":150}},"
                + "\"elements\":[{\"slot\":\"ticker\",\"anchor\":\"CENTER\",\"x\":512,\"y\":6,\"sprites\":[\"t0\"]},"
                + "{\"anchor\":\"TOP_LEFT\",\"x\":92,\"y\":141,\"sprites\":[\"p\",\"q\"],\"cycleSeconds\":1}],"
                + "\"counters\":[{\"anchor\":\"TOP_LEFT\",\"x\":92,\"y\":160,\"source\":\"damage\",\"base\":9000000,\"per\":2},"
                + "{\"anchor\":\"TOP_LEFT\",\"x\":92,\"y\":180,\"source\":\"hp_percent\"},"
                + "{\"anchor\":\"TOP_LEFT\",\"x\":92,\"y\":200,\"source\":\"kills\"},"
                + "{\"anchor\":\"TOP_LEFT\",\"x\":92,\"y\":220,\"source\":\"special_targets\",\"base\":100}],"
                + "\"stages\":{\"anchor\":\"TOP_LEFT\",\"x\":212,\"y\":108,\"thresholds\":[0,0.34,0.67],\"sprites\":[\"s0\",\"s1\",\"s2\"]},"
                + "\"rules\":[" + rules + "]}}";
        return HudPersona.parse(JsonParser.parseString(json).getAsJsonObject());
    }

    /** A neutral tick: HUD visible, gauge at 0.2, every slot full, standing still, full health. */
    private record Tick(boolean visible, float sp, int spSeq, int hit, List<Integer> held, int[] ammo, boolean guard,
                        float boost, boolean idle, int dmgSeq, int dmg, float hp) {
        static Tick base() {
            return new Tick(true, 0.2f, 0, 0, List.of(), new int[]{5, 5, 5, 1}, false, 1f, false, 0, 0, 1f);
        }
        Tick visible(boolean v) { return new Tick(v, sp, spSeq, hit, held, ammo, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick sp(float v) { return new Tick(visible, v, spSeq, hit, held, ammo, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick spSeq(int v) { return new Tick(visible, sp, v, hit, held, ammo, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick hit(int v) { return new Tick(visible, sp, spSeq, v, held, ammo, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick held(List<Integer> v) { return new Tick(visible, sp, spSeq, hit, v, ammo, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick ammo(int... v) { return new Tick(visible, sp, spSeq, hit, held, v, guard, boost, idle, dmgSeq, dmg, hp); }
        Tick guard(boolean v) { return new Tick(visible, sp, spSeq, hit, held, ammo, v, boost, idle, dmgSeq, dmg, hp); }
        Tick boost(float v) { return new Tick(visible, sp, spSeq, hit, held, ammo, guard, v, idle, dmgSeq, dmg, hp); }
        Tick idle(boolean v) { return new Tick(visible, sp, spSeq, hit, held, ammo, guard, boost, v, dmgSeq, dmg, hp); }
        Tick damage(int seq, int raw) { return new Tick(visible, sp, spSeq, hit, held, ammo, guard, boost, idle, seq, raw, hp); }
        Tick hp(float v) { return new Tick(visible, sp, spSeq, hit, held, ammo, guard, boost, idle, dmgSeq, dmg, v); }
        PersonaHudRuntime.Observation of(int unit) {
            return of(unit, 0);
        }
        PersonaHudRuntime.Observation of(int unit, int ammoResets) {
            return new PersonaHudRuntime.Observation(unit, visible, sp, spSeq, hit, held, ammo, new int[]{5, 5, 5, 1}, guard, boost,
                    idle, dmgSeq, dmg, hp, ammoResets);
        }
    }

    private static List<String> shown(PersonaHudRuntime r, String place) {
        return r.shows().stream().filter(s -> s.place().equals(place)).flatMap(s -> s.sprites().stream()).toList();
    }

    @Test void eachEventFiresItsRuleOnItsEdgeOnly() {
        var r = new PersonaHudRuntime(persona(String.join(",",
                "{\"on\":\"mount\",\"show\":\"bubble\",\"lines\":[[\"a\"]],\"seconds\":1}",
                "{\"on\":\"special_charging\",\"value\":0.5,\"show\":\"popup\",\"lines\":[[\"b\"]],\"seconds\":1}",
                "{\"on\":\"special_hit\",\"show\":\"kill\",\"lines\":[[\"c\"]],\"seconds\":1}",
                "{\"on\":\"weapon_empty\",\"slot\":2,\"show\":\"popup\",\"lines\":[[\"d\"]],\"seconds\":1}",
                "{\"on\":\"all_weapons_empty\",\"show\":\"ticker\",\"lines\":[[\"t1\"]],\"seconds\":1}",
                "{\"on\":\"guard\",\"show\":\"bubble\",\"lines\":[[\"e\"]],\"seconds\":1}",
                "{\"on\":\"boost_low\",\"value\":0.1,\"show\":\"bubble\",\"lines\":[[\"f\"]],\"seconds\":1}",
                "{\"on\":\"idle\",\"value\":0.5,\"show\":\"bubble\",\"lines\":[[\"g\"]],\"seconds\":1}")));
        var t = Tick.base();
        r.observe(t.of(7));
        assertEquals(List.of("a"), shown(r, "bubble"), "mount on the first observation");
        r.observe(t.sp(0.6f).of(7));
        assertEquals(List.of("b"), shown(r, "popup"), "special charging crosses 0.5");
        for (int i = 0; i < 25; i++) r.observe(t.sp(0.6f).of(7));
        assertEquals(List.of(), shown(r, "popup"), "expired, and staying above 0.5 fires nothing");
        r.observe(t.sp(0.6f).hit(2).of(7));
        assertEquals(List.of("c"), shown(r, "kill"));
        r.observe(t.sp(0.6f).hit(2).ammo(5, 5, 0, 1).of(7));
        assertEquals(List.of("d"), shown(r, "popup"));
        r.observe(t.sp(0.6f).ammo(0, 0, 0, 1).of(7));
        assertEquals("t1", r.elementSprite(r.persona().elements().getFirst(), r.shows()), "ticker replaced while shown");
        r.observe(t.sp(0.6f).guard(true).of(7));
        assertEquals(List.of("e"), shown(r, "bubble"));
        r.observe(t.sp(0.6f).boost(0.05f).of(7));
        assertEquals(List.of("f"), shown(r, "bubble"));
        for (int i = 0; i < 9; i++) r.observe(t.sp(0.6f).idle(true).of(7));
        assertNotEquals(List.of("g"), shown(r, "bubble"), "not idle long enough");
        r.observe(t.sp(0.6f).idle(true).of(7));
        assertEquals(List.of("g"), shown(r, "bubble"), "idle for 10 ticks");
        for (int i = 0; i < 40; i++) r.observe(t.sp(0.6f).idle(true).of(7));
        assertEquals(List.of(), shown(r, "bubble"), "fires once per idle stretch");
    }

    @Test void ammoResetFiresWhenTheUnitsResetIsUsedNotWhenItsWeaponsAreEmpty() {
        var r = new PersonaHudRuntime(persona("{\"on\":\"ammo_reset\",\"show\":\"ticker\",\"lines\":[[\"t1\"]],\"seconds\":1}"));
        var t = Tick.base();
        var ticker = r.persona().elements().getFirst();
        r.observe(t.of(7));
        r.observe(t.ammo(0, 0, 0, 1).of(7));
        assertEquals("t0", r.elementSprite(ticker, r.shows()), "every weapon empty, no reset used");
        r.observe(t.of(7, 1));
        assertEquals("t1", r.elementSprite(ticker, r.shows()), "the reset refilled them");
        for (int i = 0; i < 25; i++) r.observe(t.of(7, 1));
        r.observe(t.of(7, 0));
        assertEquals("t0", r.elementSprite(ticker, r.shows()), "a new sortie's count starts again");
    }

    @Test void cooldownAndHiddenHudTime() {
        var r = new PersonaHudRuntime(persona("{\"on\":\"special_used\",\"show\":\"popup\",\"lines\":[[\"a\",\"b\",\"c\"]],\"seconds\":1,\"cooldown\":4}"));
        var t = Tick.base();
        r.observe(t.of(3));
        r.observe(t.spSeq(1).visible(false).of(3));
        for (int i = 0; i < 30; i++) r.observe(t.spSeq(1).visible(false).of(3));
        assertEquals(1, shown(r, "popup").size(), "time does not run while the HUD is hidden");
        for (int i = 0; i < 20; i++) r.observe(t.spSeq(1).of(3));
        assertEquals(0, shown(r, "popup").size(), "then lasts its seconds");
        r.observe(t.spSeq(2).of(3));
        assertEquals(0, shown(r, "popup").size(), "inside the 4 s cooldown (fired at tick 2, now tick 53)");
        for (int i = 0; i < 40; i++) r.observe(t.spSeq(2).of(3));
        r.observe(t.spSeq(3).of(3));
        assertEquals(1, shown(r, "popup").size(), "after the cooldown");
        var again = new PersonaHudRuntime(persona("{\"on\":\"special_used\",\"show\":\"popup\",\"lines\":[[\"a\",\"b\",\"c\"]],\"seconds\":1,\"cooldown\":2}"));
        again.observe(t.of(3));
        again.observe(t.spSeq(1).visible(false).of(3));
        assertEquals(1, shown(again, "popup").size(), "fired while hidden, waiting to be seen");
    }

    @Test void killsCountersStagesAndStamps() {
        var r = new PersonaHudRuntime(persona(String.join(",",
                "{\"on\":\"kill\",\"show\":\"kill\",\"lines\":[[\"h\"]],\"seconds\":2}",
                "{\"on\":\"special_target\",\"show\":\"stamp\",\"lines\":[[\"a\"],[\"b\",\"c\",\"d\"]]}")));
        var t = Tick.base();
        r.observe(t.of(9));
        r.kill(42);
        assertEquals(List.of("h"), shown(r, "kill"));
        var counters = r.persona().counters();
        r.observe(t.damage(1, 300).hp(0.87f).of(9));
        r.observe(t.damage(1, 300).hp(0.87f).of(9));
        r.observe(t.damage(2, 50).hp(0.87f).held(List.of(11, 12)).of(9));
        assertEquals(9_000_700, r.counterValue(counters.get(0)), "damage counted once per report");
        assertEquals(87, r.counterValue(counters.get(1)));
        assertEquals(1, r.counterValue(counters.get(2)));
        assertEquals(102, r.counterValue(counters.get(3)));
        var stamps = r.shows().stream().filter(s -> s.place().equals("stamp")).toList();
        assertEquals(List.of(11, 12), stamps.stream().map(PersonaHudRuntime.Show::targetId).toList());
        assertEquals("a", stamps.getFirst().sprites().getFirst());
        r.observe(t.held(List.of(12)).of(9));
        assertEquals(stamps.get(1).sprites(), r.shows().stream().filter(s -> s.place().equals("stamp")).findFirst().orElseThrow().sprites(),
                "a target keeps its variant");
        assertEquals(102, r.counterValue(counters.get(3)), "distinct targets ever held");
        assertEquals("s0", r.stageSprite());
        r.observe(t.sp(0.5f).of(9));
        assertEquals("s1", r.stageSprite());
        r.observe(t.sp(1f).of(9));
        assertEquals("s2", r.stageSprite());
        assertEquals(List.of("digit_9", "digit_comma", "digit_0", "digit_0", "digit_0", "digit_comma", "digit_7", "digit_0", "digit_0"),
                r.digits(9_000_700));
    }

    @Test void cyclesAndOneUnitPerRuntime() {
        var r = new PersonaHudRuntime(persona("{\"on\":\"kill\",\"show\":\"kill\",\"lines\":[[\"h\"]],\"seconds\":2}"));
        var cycling = r.persona().elements().get(1);
        r.observe(Tick.base().of(5));
        assertEquals("p", r.elementSprite(cycling, r.shows()));
        for (int i = 0; i < 20; i++) r.observe(Tick.base().of(5));
        assertEquals("q", r.elementSprite(cycling, r.shows()));
        assertThrows(IllegalStateException.class, () -> r.observe(Tick.base().of(6)));
    }
}
