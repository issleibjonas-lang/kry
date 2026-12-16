package dev.kryptonpowers;

public enum Ability {
    HEAT_VISION, FROST_BREATH, THUNDERCLAP, PUNCH, GRAB, FLIGHT,
    SPEED_UP, SPEED_DOWN, SOLAR_PULSE, DIVE;

    public static Ability byId(int id) {
        Ability[] v = values();
        return id >= 0 && id < v.length ? v[id] : null;
    }
}
