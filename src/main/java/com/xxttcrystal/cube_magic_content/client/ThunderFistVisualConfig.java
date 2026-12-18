package com.xxttcrystal.cube_magic_content.client;

import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Local lightning appearance, with no Minecraft client-class references; safe to register on both distributions. */
public final class ThunderFistVisualConfig {
    private static final List<String> DEFAULT_LAYERS = List.of("E6F3FF 1.0 0", "90BEFF 0.28 0", "6BA5FF 0.10 0.5");
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.ConfigValue<List<? extends String>> LAYERS;
    private static List<? extends String> previous;
    private static PixelLightning cached = parse(DEFAULT_LAYERS);

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        LAYERS = builder.comment(
                "Thunder fist lightning layers, ordered from the one-pixel core outwards (maximum 8).",
                "Each entry is: RRGGBB opacity gapPixels. Opacity: 0..1; gap: 0..16 model pixels (1 pixel = 1/16 block).",
                "Each enclosing layer adds one pixel on every side plus this gap. The core's gap is ignored.",
                "Example: [\"FFFFFF 1.0 0\", \"4488FF 0.3 0.5\"]. One entry gives only the core.",
                "Only affects this client; no change to hit detection, damage or the server.")
                .defineList("lightningLayers", DEFAULT_LAYERS, () -> "4488FF 0.25 0", ThunderFistVisualConfig::validLayer);
        SPEC = builder.build();
    }

    private ThunderFistVisualConfig() {}

    public static PixelLightning style() {
        List<? extends String> values = SPEC.isLoaded() ? LAYERS.get() : DEFAULT_LAYERS;
        if (!values.equals(previous)) {
            cached = parse(values);
            previous = List.copyOf(values);
        }
        return cached;
    }

    private static PixelLightning parse(List<? extends String> values) {
        return new PixelLightning(values.stream().limit(PixelLightning.MAX_LAYERS).map(ThunderFistVisualConfig::layer).toList());
    }

    private static boolean validLayer(Object value) {
        if (!(value instanceof String text)) return false;
        try {
            layer(text);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static PixelLightning.Layer layer(String text) {
        String[] fields = text.trim().split("\\s+");
        if (fields.length != 3 || !fields[0].matches("[0-9a-fA-F]{6}"))
            throw new IllegalArgumentException("Expected RRGGBB opacity gapPixels");
        return new PixelLightning.Layer(Integer.parseInt(fields[0], 16), Float.parseFloat(fields[1]), Double.parseDouble(fields[2]));
    }
}
