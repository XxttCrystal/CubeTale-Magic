package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastFailure;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastSource;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCaster;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellChain;
import com.xxttcrystal.cube_tale_magic_lib.client.learning.ObservatoryScreen;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellBarHud;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellKeys;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellWheelScreen;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/**
 * Focused check of the 2026-10-24 UI and input tweaks only: spell bar beside the hotbar (clear of chat, shifted by the
 * off-hand slot), rebindable scroll modifier without a sneak conflict, movement under the open wheel, other spells
 * during a waiting chain, and observatory parent links. Report: {@code runs/ui-smoke/ui-smoke-report.json}.
 */
public final class UiTweaksSmokeClient {
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final String world = "ui-smoke-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 240_000_000_000L;
    private boolean requested, finished;
    private int index, ticks, setupTicks;
    private Vec3 wheelStart;

    private record Step(String name, BooleanSupplier body) {}

    public UiTweaksSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }

    private void waitTicks(int count) { steps.add(new Step("wait " + count, () -> ticks >= count)); }

    private void server(Runnable body) {
        var mc = Minecraft.getInstance();
        mc.getSingleplayerServer().execute(body);
    }

    private ServerPlayer serverPlayer() {
        return Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().getFirst();
    }

    private void buildSteps() {
        once("setup", () -> server(() -> {
            var player = serverPlayer();
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            player.serverLevel().setDayTime(6000);
            player.teleportTo(0.5, -60, 0.5);
            player.setYRot(0);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            Mana.set(player, 1000);
            player.getAttribute(ModAttributes.get("spell_slots")).setBaseValue(4);
            var spells = List.of(ContentSpells.FIREBALL, ContentSpells.MAGIC_MISSILE, ContentSpells.THUNDER_RUSH_FISTS,
                    ContentSpells.LIFE_BLOOM);
            for (int i = 0; i < spells.size(); i++) {
                SpellKnowledge.learn(player, spells.get(i).getId(), SpellKnowledge.LearnSource.API);
                SpellSlots.set(player, i, Optional.of(spells.get(i).getId()));
            }
            SpellSlots.select(player, 3);
        }));
        waitTicks(20);
        once("bar beside the hotbar", () -> {
            var mc = Minecraft.getInstance();
            for (int i = 0; i < 10; i++) mc.gui.getChat().addMessage(Component.literal("chat line " + i + " — the spell bar must stay clear of it"));
            int gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
            int x = SpellBarHud.originX(gw, 4, mc.player), y = SpellBarHud.originY(gw, gh, 4, mc.player);
            check("bar on the hotbar row, below the chat", y >= gh - 40 && y + SpellBarHud.height() <= gh, x + "," + y + " of " + gw + "x" + gh);
            check("bar ends left of the hotbar", SpellBarHud.side(gw, 4, mc.player) == SpellBarHud.Side.LEFT
                    && x + SpellBarHud.width(4) <= gw / 2 - 91 - 4 && x >= 6, x);
        });
        waitTicks(3);
        once("bar screenshot", () -> shot("ui-spellbar.png"));
        once("off-hand item", () -> server(() -> serverPlayer().setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD))));
        waitTicks(5);
        once("bar moves for the off-hand slot", () -> {
            var mc = Minecraft.getInstance();
            int gw = mc.getWindow().getGuiScaledWidth();
            int x = SpellBarHud.originX(gw, 4, mc.player), y = SpellBarHud.originY(gw, mc.getWindow().getGuiScaledHeight(), 4, mc.player);
            var side = SpellBarHud.side(gw, 4, mc.player);
            check("off-hand slot is never covered", side == SpellBarHud.Side.LEFT ? x + SpellBarHud.width(4) <= gw / 2 - 91 - 29 - 4
                    : side == SpellBarHud.Side.RIGHT && x >= gw / 2 + 91 + 4 && x + SpellBarHud.width(4) <= gw - 6, side + " " + x);
            check("still below the chat", y >= mc.getWindow().getGuiScaledHeight() - 40, y);
            shot("ui-spellbar-offhand.png");
        });
        once("scroll modifier key", () -> {
            var mc = Minecraft.getInstance();
            KeyMapping modifier = SpellKeys.SCROLL_MODIFIER;
            check("scroll modifier registered in controls", List.of(mc.options.keyMappings).contains(modifier), "");
            check("default left Shift", modifier.getDefaultKey().getValue() == GLFW.GLFW_KEY_LEFT_SHIFT, modifier.getDefaultKey());
            var alt = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_LEFT_ALT);
            modifier.setKey(alt);
            KeyMapping.resetMapping();
            KeyMapping.set(alt, true);
            var event = new InputEvent.MouseScrollingEvent(0, -1, false, false, false, 0, 0);
            SpellKeys.scroll(event);
            check("rebound modifier steps the spell bar", event.isCanceled(), "");
            KeyMapping.set(alt, false);
            var plain = new InputEvent.MouseScrollingEvent(0, -1, false, false, false, 0, 0);
            SpellKeys.scroll(plain);
            check("released modifier leaves the hotbar scroll alone", !plain.isCanceled(), "");
        });
        waitTicks(5);
        once("sneak still works on the shared default key", () -> {
            var mc = Minecraft.getInstance();
            SpellKeys.SCROLL_MODIFIER.setKey(SpellKeys.SCROLL_MODIFIER.getDefaultKey());
            KeyMapping.resetMapping();
            var shift = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_LEFT_SHIFT);
            KeyMapping.set(shift, true);
            check("left Shift holds sneak and the modifier together", mc.options.keyShift.isDown() && SpellKeys.SCROLL_MODIFIER.isDown(), "");
            KeyMapping.set(shift, false);
        });
        once("selection followed the rebound key", () -> {
            var mc = Minecraft.getInstance();
            check("slot stepped from 3 to 0", SpellSlots.get(mc.player).selected(4) == 0, SpellSlots.get(mc.player).selected());
            SpellKeys.SCROLL_MODIFIER.setKey(SpellKeys.SCROLL_MODIFIER.getDefaultKey());
            KeyMapping.resetMapping();
            mc.options.save();
            wheelStart = mc.player.position();
            SpellWheelScreen.heldKeys = key -> key == mc.options.keyUp;
            mc.setScreen(new SpellWheelScreen(null, SpellBarHud.visibleSlots(mc.player), 0));
        });
        waitTicks(15);
        once("moving under the wheel", () -> {
            var mc = Minecraft.getInstance();
            double moved = mc.player.position().subtract(wheelStart).horizontalDistance();
            check("wheel stays open", mc.screen instanceof SpellWheelScreen, mc.screen);
            check("player walks while the wheel is open", moved > 1, moved);
            shot("ui-wheel-moving.png");
            SpellWheelScreen.heldKeys = key -> false;
            wheelStart = mc.player.position();
        });
        waitTicks(10);
        once("released keys stop under the wheel", () -> {
            var mc = Minecraft.getInstance();
            check("no drift without keys", mc.player.position().subtract(wheelStart).horizontalDistance() < 0.3,
                    mc.player.position().subtract(wheelStart).horizontalDistance());
            mc.setScreen(null);
            SpellWheelScreen.heldKeys = key -> SpellKeysAccess.physical(key);
        });
        once("chain then other spells", () -> server(() -> {
            var player = serverPlayer();
            SpellCaster.clearCooldowns(player);
            check("chain default allows other spells", ContentSpells.THUNDER_RUSH_FISTS_CHAIN.get().allowOtherSpells()
                    && !SpellChain.builder().head(ContentSpells.THUNDER_RUSH_FISTS).exclusive().build().allowOtherSpells(), "");
            check("first fist starts the chain", SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.API).succeeded(), "");
            var missile = SpellCaster.cast(player, ContentSpells.MAGIC_MISSILE, CastSource.API);
            check("other spell allowed during the chain window", missile.succeeded(), missile.failureReason());
            check("chain still waiting after the other spell", SpellCaster.chainStatus(player).isPresent(), "");
        }));
        waitTicks(2);
        once("continue chain", () -> server(() -> {
            var player = serverPlayer();
            check("chain continues after switching", SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.API).succeeded()
                    && SpellCaster.chainStatus(player).map(s -> s.segments() == 2).orElse(false), SpellCaster.chainStatus(player));
            var fireball = SpellCaster.cast(player, ContentSpells.FIREBALL, CastSource.API);
            check("chant spell allowed during the chain window", fireball.succeeded() && SpellCaster.isCasting(player), fireball.failureReason());
            var busy = SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.API);
            check("chain waits while another spell chants", busy.failureReason().equals(Optional.of(CastFailure.ALREADY_CASTING)), busy.failureReason());
        }));
        waitTicks(8);
        once("chain after the chant", () -> server(() -> {
            var player = serverPlayer();
            check("chant resolved, chain window still open", !SpellCaster.isCasting(player) && SpellCaster.chainStatus(player).isPresent(), "");
            check("third fist after the fireball", SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.API).succeeded(), "");
        }));
        waitTicks(30);
        once("chain window keeps counting", () -> server(() ->
                check("chain timed out on its own window", SpellCaster.chainStatus(serverPlayer()).isEmpty(), SpellCaster.chainStatus(serverPlayer())))
        );
        once("open observatory", () -> Minecraft.getInstance().setScreen(new ObservatoryScreen(BlockPos.ZERO)));
        waitTicks(4);
        once("jump to life bloom", () -> {
            var screen = (ObservatoryScreen) Minecraft.getInstance().screen;
            check("jumpTo finds life bloom", screen.jumpTo(ContentSpells.LIFE_BLOOM.getId())
                    && ContentSpells.LIFE_BLOOM.getId().equals(screen.selected()), screen.selected());
        });
        waitTicks(3);
        once("click parent link", () -> {
            var screen = (ObservatoryScreen) Minecraft.getInstance().screen;
            int bloomPage = screen.page();
            shot("ui-observatory-before.png");
            int[] link = screen.parentLinkCentre(ContentSpells.MAGIC_MISSILE.getId());
            check("parent name is a link", link != null, "");
            if (link == null) return;
            check("clicking the parent link is handled", screen.mouseClicked(link[0], link[1], 0), "");
            check("parent selected", ContentSpells.MAGIC_MISSILE.getId().equals(screen.selected()), screen.selected());
            check("switched to the parent's page", screen.page() != bloomPage, screen.page());
        });
        waitTicks(3);
        once("observatory after jump", () -> shot("ui-observatory-after.png"));
    }

    /** Smoke-only access to the physical key reader without widening the library API. */
    private static final class SpellKeysAccess {
        static boolean physical(KeyMapping key) {
            var window = Minecraft.getInstance().getWindow().getWindow();
            var bound = key.getKey();
            if (bound.getType() == InputConstants.Type.MOUSE) return GLFW.glfwGetMouseButton(window, bound.getValue()) == GLFW.GLFW_PRESS;
            return bound.getValue() >= 0 && InputConstants.isKeyDown(window, bound.getValue());
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("timeout at " + index);
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false, new GameRules(),
                                WorldDataConfiguration.DEFAULT),
                        new WorldOptions(13L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
            if (index == 0 && (mc.screen != null || ++setupTicks < 60)) return;
            if (index >= steps.size()) {
                finish(mc);
                return;
            }
            mc.player.setYRot(0);
            mc.player.setXRot(10);
            Step step = steps.get(index);
            if (step.body().getAsBoolean()) {
                index++;
                ticks = 0;
            } else if (++ticks > 400) {
                throw new AssertionError("step stuck: " + step.name());
            }
        } catch (Throwable error) {
            check("client failure at step " + index, false, error);
            LogUtils.getLogger().error("UI smoke failure", error);
            finish(mc);
        }
    }

    private synchronized void check(String name, boolean ok, Object detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name);
        entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", String.valueOf(detail));
        checks.add(entry);
        LogUtils.getLogger().info("UI smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private static void shot(String file) {
        var mc = Minecraft.getInstance();
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        synchronized (this) {
            boolean passed = index >= steps.size() && !checks.isEmpty() && checks.stream().allMatch(c -> c.get("status").equals("passed"));
            report.put("status", passed ? "passed" : "failed");
            report.put("completedAt", Instant.now().toString());
            report.put("steps", index + "/" + steps.size());
            report.put("checks", new ArrayList<>(checks));
        }
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("ui-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) {
            LogUtils.getLogger().error("UI smoke report", error);
        }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }
}
