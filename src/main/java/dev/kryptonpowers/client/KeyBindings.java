package dev.kryptonpowers.client;

import dev.kryptonpowers.Ability;
import net.minecraft.client.KeyMapping;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;
import java.util.Map;

public final class KeyBindings {
    private KeyBindings() {}

    public static final String CATEGORY = "key.categories.kryptonpowers";
    public static final Map<Ability, KeyMapping> ABILITY_KEYS = new EnumMap<>(Ability.class);
    public static final KeyMapping XRAY = new KeyMapping("key.kryptonpowers.xray", GLFW.GLFW_KEY_X, CATEGORY);

    private static void add(Ability a, String name, int key) {
        ABILITY_KEYS.put(a, new KeyMapping("key.kryptonpowers." + name, key, CATEGORY));
    }

    static {
        add(Ability.HEAT_VISION, "heat_vision", GLFW.GLFW_KEY_R);
        add(Ability.FROST_BREATH, "frost_breath", GLFW.GLFW_KEY_G);
        add(Ability.THUNDERCLAP, "thunderclap", GLFW.GLFW_KEY_V);
        add(Ability.PUNCH, "punch", GLFW.GLFW_KEY_B);
        add(Ability.GRAB, "grab", GLFW.GLFW_KEY_H);
        add(Ability.FLIGHT, "flight", GLFW.GLFW_KEY_J);
        add(Ability.SPEED_UP, "speed_up", GLFW.GLFW_KEY_RIGHT_BRACKET);
        add(Ability.SPEED_DOWN, "speed_down", GLFW.GLFW_KEY_LEFT_BRACKET);
        add(Ability.SOLAR_PULSE, "solar_pulse", GLFW.GLFW_KEY_Y);
        add(Ability.DIVE, "dive", GLFW.GLFW_KEY_N);
    }
}
