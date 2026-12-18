package com.xxttcrystal.cube_magic_content.smoke;

import com.xxttcrystal.cube_magic_content.entity.WaterRipple;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.CastInputClient;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.mixin.client.MinecraftUseAccessor;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import top.theillusivec4.curios.api.CuriosApi;

/** Real NeoForge input events and C2S controls for tap channels; runs after the existing ripple checks. */
final class TapChannelInputSmokeClient {
    private record Step(String name, BooleanSupplier body) {}
    private record Probe(String name, Consumer<Minecraft> body) {}
    private final RippleSpellSmokeClient.Reporter report;
    private final List<Step> steps = new ArrayList<>();
    private final List<CastEndReason> endings = new ArrayList<>();
    private volatile Probe clientProbe;
    private ServerPlayer player;
    private int index, ticks, probeTicks, castId, resolves, chargeResolves;

    TapChannelInputSmokeClient(RippleSpellSmokeClient.Reporter report) {
        this.report = report;
        NeoForge.EVENT_BUS.addListener((SpellEvent.Resolved event) -> {
            if (event.context().caster() != player) return;
            if (event.context().spell() == ContentSpells.RIPPLE.get()) resolves++;
            if (event.context().spell() == RippleSmokeClient.CHARGE.get()) chargeResolves++;
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().caster() == player && event.context().spell() == ContentSpells.RIPPLE.get()) endings.add(event.reason());
        });
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void until(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { until("wait " + count, () -> ticks >= count); }
    private void input(String name, Consumer<Minecraft> body) {
        until("client " + name, () -> {
            if (ticks == 0) { clientProbe = new Probe(name, body); probeTicks = 0; }
            return clientProbe == null;
        });
    }
    private void check(String name, boolean ok, Object detail) { report.check("tap channel " + name, ok, detail); }
    private void close(String name, double value, double expected) {
        check(name, Math.abs(value - expected) < 0.001, value + " expected " + expected);
    }
    private boolean active() { return SpellCaster.isCasting(player); }
    private int activeId() { return SpellCaster.activeCast(player).orElseThrow().castId(); }
    private boolean channeling() { return SpellCaster.activeCast(player).filter(SpellCastContext::channeling).isPresent(); }
    private void stillActive(String name, boolean warmup) {
        check(name, active() && activeId() == castId && endings.isEmpty()
                && (!warmup || SpellCaster.activeCast(player).orElseThrow().channelWarmup()), SpellCaster.activeCast(player));
    }
    private void settled(String name, boolean core) {
        check(name + " cancels exactly once", !active() && endings.equals(List.of(CastEndReason.CANCELLED)), endings);
        check(name + " had emitted paid waves", resolves > 0, resolves);
        close(name + " pays only emitted wave shares", Mana.get(player), 1000 - resolves * 30.0 / 11);
        int cooldown = SpellCaster.cooldown(player, ContentSpells.RIPPLE);
        check(name + " preserves expected cooldown", core ? cooldown == 0 : cooldown > 270 && cooldown <= 300, cooldown);
        check(name + " retains already emitted waves", !player.serverLevel().getEntitiesOfClass(WaterRipple.class,
                player.getBoundingBox().inflate(100)).isEmpty(), resolves);
    }

    private void buildSteps() {
        input("release old inputs", TapChannelInputSmokeClient::releaseAll);
        once("prepare V warmup", () -> prepare(ManaBraceletItem.Mode.KEY, 10, false));
        input("V starts warmup", mc -> key(mc, GLFW.GLFW_PRESS));
        until("V warmup starts", this::active);
        once("V warmup capture", () -> {
            castId = activeId();
            check("V begins PLAYER warmup", SpellCaster.activeCast(player).orElseThrow().channelWarmup()
                    && SpellCaster.activeCast(player).orElseThrow().source() == CastSource.PLAYER, SpellCaster.activeCast(player));
            close("V warmup is unpaid", Mana.get(player), 1000);
        });
        input("V keyboard repeats", mc -> { key(mc, GLFW.GLFW_REPEAT); key(mc, GLFW.GLFW_REPEAT); });
        once("V repeat check", () -> stillActive("V hold and keyboard repeats keep original warmup", true));
        input("V releases during warmup", mc -> key(mc, GLFW.GLFW_RELEASE));
        waitTicks(3);
        once("V warmup release check", () -> stillActive("V release keeps original warmup", true));
        until("V tap enters channel", this::channeling);
        input("fresh V cancels", mc -> key(mc, GLFW.GLFW_PRESS));
        until("V cancel arrives", () -> !active());
        once("V cancel settlement", () -> settled("V after warmup release", false));
        input("release V", TapChannelInputSmokeClient::releaseAll);

        once("prepare V channel release", () -> prepare(ManaBraceletItem.Mode.KEY, 1, false));
        input("V starts channel", mc -> key(mc, GLFW.GLFW_PRESS));
        until("held V enters channel", this::channeling);
        once("V channel capture", () -> castId = activeId());
        input("V repeats during channel", mc -> { key(mc, GLFW.GLFW_REPEAT); key(mc, GLFW.GLFW_REPEAT); });
        once("V channel hold check", () -> stillActive("V repeat keeps original channel", false));
        input("V releases during channel", mc -> key(mc, GLFW.GLFW_RELEASE));
        waitTicks(3);
        once("V channel release check", () -> stillActive("V release keeps original channel", false));
        input("right cancels V channel", TapChannelInputSmokeClient::rightPress);
        until("right cancellation arrives", () -> !active());
        once("cross input settlement", () -> settled("right click after V release", false));
        input("cancel press retries", mc -> { use(mc); use(mc); });
        waitTicks(3);
        once("cancel retry check", () -> check("held cancelled inputs do not restart", !active(), SpellCaster.activeCast(player)));
        input("release cancelled inputs", TapChannelInputSmokeClient::releaseAll);

        once("prepare HAND warmup", () -> prepare(ManaBraceletItem.Mode.HAND, 10, false));
        input("HAND starts warmup", mc -> {
            check("empty hand and HAND bracelet reach client", mc.player.getMainHandItem().isEmpty()
                    && ManaBraceletItem.wornMode(mc.player) == ManaBraceletItem.Mode.HAND, mc.player.getMainHandItem());
            rightPress(mc);
        });
        until("HAND warmup starts", this::active);
        once("HAND warmup capture", () -> castId = activeId());
        input("HAND held use retries", mc -> { use(mc); use(mc); use(mc); });
        once("HAND hold check", () -> stillActive("HAND held use retries keep original warmup", true));
        input("HAND releases during warmup", TapChannelInputSmokeClient::rightRelease);
        waitTicks(3);
        once("HAND warmup release check", () -> stillActive("HAND release keeps original warmup", true));
        until("HAND tap enters channel", this::channeling);
        input("fresh right cancels HAND", TapChannelInputSmokeClient::rightPress);
        until("HAND cancellation arrives", () -> !active());
        once("HAND cancel settlement", () -> settled("HAND after warmup release", false));
        input("HAND cancel held retries", mc -> { use(mc); use(mc); });
        waitTicks(3);
        once("HAND cancel retry check", () -> check("held cancelled HAND does not restart", !active(), SpellCaster.activeCast(player)));
        input("release HAND", TapChannelInputSmokeClient::releaseAll);

        once("prepare HAND channel release", () -> prepare(ManaBraceletItem.Mode.HAND, 1, false));
        input("HAND starts channel", TapChannelInputSmokeClient::rightPress);
        until("held HAND enters channel", this::channeling);
        once("HAND channel capture", () -> castId = activeId());
        input("HAND releases during channel", TapChannelInputSmokeClient::rightRelease);
        waitTicks(3);
        once("HAND channel release check", () -> stillActive("HAND release keeps original channel", false));
        input("V cancels HAND channel", mc -> key(mc, GLFW.GLFW_PRESS));
        until("V cancels HAND", () -> !active());
        once("HAND cross cancel settlement", () -> settled("V after HAND release", false));
        input("release cross cancelled inputs", TapChannelInputSmokeClient::releaseAll);

        once("prepare real core", () -> prepare(ManaBraceletItem.Mode.KEY, 10, true));
        input("real core use", mc -> {
            check("ordinary ripple core reaches client", mc.player.getMainHandItem().is(ModItems.SPELL_CORE.get()), mc.player.getMainHandItem());
            rightPress(mc);
        });
        until("core warmup starts", this::active);
        once("core warmup releaseUsing", () -> {
            castId = activeId();
            check("core use starts CORE warmup without item hold", SpellCaster.activeCast(player).orElseThrow().source() == CastSource.CORE
                    && SpellCaster.activeCast(player).orElseThrow().channelWarmup() && !player.isUsingItem(), SpellCaster.activeCast(player));
            releaseCore(); stillActive("core releaseUsing keeps warmup", true);
        });
        input("core physical release", TapChannelInputSmokeClient::rightRelease);
        waitTicks(3);
        once("core warmup release check", () -> stillActive("core physical release keeps warmup", true));
        until("core tap enters channel", this::channeling);
        once("core channel releaseUsing", () -> { releaseCore(); stillActive("core releaseUsing keeps channel", false); });
        input("V cancels core", mc -> key(mc, GLFW.GLFW_PRESS));
        until("core cancellation arrives", () -> !active());
        once("core settlement", () -> {
            settled("ordinary core", true);
            check("resolved cancelled core consumes exactly one item", player.getMainHandItem().is(ModItems.SPELL_CORE.get())
                    && player.getMainHandItem().getCount() == 1, player.getMainHandItem());
        });
        input("release core inputs", TapChannelInputSmokeClient::releaseAll);

        once("prepare unpaid warmup cancellation", () -> prepare(ManaBraceletItem.Mode.KEY, 10, false));
        input("V starts unpaid warmup", mc -> key(mc, GLFW.GLFW_PRESS));
        until("unpaid warmup begins", this::active);
        input("release unpaid warmup input", mc -> key(mc, GLFW.GLFW_RELEASE));
        input("fresh right cancels unpaid warmup", TapChannelInputSmokeClient::rightPress);
        until("unpaid warmup cancellation arrives", () -> !active());
        once("unpaid warmup settlement", () -> {
            check("fresh press cancels opening warmup exactly once", endings.equals(List.of(CastEndReason.CANCELLED))
                    && resolves == 0, endings + " / " + resolves);
            close("opening cancellation spends no mana", Mana.get(player), 1000);
            close("opening cancellation starts no cooldown", SpellCaster.cooldown(player, ContentSpells.RIPPLE), 0);
        });
        input("release unpaid cancellation", TapChannelInputSmokeClient::releaseAll);

        once("prepare neighboring charge", () -> {
            prepare(ManaBraceletItem.Mode.KEY, 1, false);
            SpellKnowledge.learn(player, RippleSmokeClient.CHARGE.getId(), SpellKnowledge.LearnSource.API);
            SpellSlots.set(player, 0, Optional.of(RippleSmokeClient.CHARGE.getId()));
            chargeResolves = 0;
        });
        input("V starts held charge", mc -> key(mc, GLFW.GLFW_PRESS));
        until("charge begins", this::active);
        once("charge mode check", () -> check("V still starts held-charge mode", SpellCaster.activeCast(player)
                .orElseThrow().properties().mode() == CastMode.CHARGE_HOLD, SpellCaster.activeCast(player)));
        input("V releases held charge", mc -> key(mc, GLFW.GLFW_RELEASE));
        until("physical release resolves charge", () -> !active());
        once("charge settlement", () -> {
            check("held charge resolves exactly once on physical release", chargeResolves == 1, chargeResolves);
            close("held charge spends one payment", Mana.get(player), 995);
            check("held charge starts normal cooldown", SpellCaster.cooldown(player, RippleSmokeClient.CHARGE) > 0,
                    SpellCaster.cooldown(player, RippleSmokeClient.CHARGE));
            SpellSlots.set(player, 0, Optional.of(ContentSpells.RIPPLE.getId()));
            player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
        });
        input("release all final inputs", TapChannelInputSmokeClient::releaseAll);
        once("prepare delayed marker cross press", () -> {
            prepare(ManaBraceletItem.Mode.KEY, 10, false);
            player.serverLevel().setBlockAndUpdate(player.blockPosition().south(2), Blocks.CHEST.defaultBlockState());
        });
        input("cross press without marker while V remains held", mc -> {
            key(mc, GLFW.GLFW_PRESS);
            // Process the queued input in this client callback, before any server marker can be delivered.
            CastInputClient.tick(new ClientTickEvent.Post());
            check("latency fixture has no marker and original V stays down", ClientSpellState.marker(mc.player).isEmpty()
                    && CastInputClient.CAST.isDown(), "");
            var pos = mc.player.blockPosition().south(2);
            mc.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
            rightPress(mc);
        });
        until("server handles marker-free cross press", () -> !active() && !endings.isEmpty());
        once("delayed marker cancellation settlement", () -> {
            check("marker-free cross press cancels exactly once before first wave", resolves == 0
                    && endings.equals(List.of(CastEndReason.CANCELLED)), endings);
            close("marker-free warmup cancellation remains free", Mana.get(player), 1000);
            check("marker-free cancel wins over chest interaction", player.containerMenu == player.inventoryMenu,
                    player.containerMenu);
            player.serverLevel().setBlockAndUpdate(player.blockPosition().south(2), Blocks.AIR.defaultBlockState());
            player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
        });
        input("release delayed-marker inputs", TapChannelInputSmokeClient::releaseAll);
        once("prepare rejected press without marker", () -> {
            prepare(ManaBraceletItem.Mode.KEY, 1, false);
            Mana.set(player, 0);
            player.serverLevel().setBlockAndUpdate(player.blockPosition().south(2), Blocks.CHEST.defaultBlockState());
        });
        input("V attempts unfunded channel", mc -> key(mc, GLFW.GLFW_PRESS));
        waitTicks(8);
        once("rejected press settlement", () -> check("unfunded press has no cast or marker to await",
                !active() && resolves == 0 && endings.isEmpty(), SpellCaster.activeCast(player)));
        input("interact after rejected press while V remains held", mc -> {
            check("rejected input still has original V down and no marker", CastInputClient.CAST.isDown()
                    && ClientSpellState.marker(mc.player).isEmpty(), "");
            var pos = mc.player.blockPosition().south(2);
            mc.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
            rightPress(mc);
        });
        until("chest opens after rejected press", () -> player.containerMenu != player.inventoryMenu);
        once("rejection acknowledgement permits interaction", () -> {
            check("rejected press does not swallow later chest interaction", !active()
                    && player.containerMenu != player.inventoryMenu, player.containerMenu);
            player.closeContainer();
            player.serverLevel().setBlockAndUpdate(player.blockPosition().south(2), Blocks.AIR.defaultBlockState());
        });
        input("release rejected press inputs", TapChannelInputSmokeClient::releaseAll);
    }

    private void prepare(ManaBraceletItem.Mode mode, double chantMultiplier, boolean core) {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player);
        player.serverLevel().getEntitiesOfClass(WaterRipple.class, player.getBoundingBox().inflate(100)).forEach(WaterRipple::discard);
        player.removeAllEffects(); player.invulnerableTime = 0; player.setHealth(20);
        player.setDeltaMovement(Vec3.ZERO); player.setYRot(0); player.setXRot(0);
        player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
        player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
        player.getAttribute(ModAttributes.get("charge_speed")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(chantMultiplier);
        SpellKnowledge.learn(player, ContentSpells.RIPPLE.getId(), 10, SpellKnowledge.LearnSource.API);
        SpellKnowledge.setLevel(player, ContentSpells.RIPPLE.getId(), 1);
        SpellSlots.set(player, 0, Optional.of(ContentSpells.RIPPLE.getId())); SpellSlots.select(player, 0);
        var bracelet = new ItemStack(ModItems.MANA_BRACELET.get()); ManaBraceletItem.setMode(bracelet, mode);
        CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow()
                .getStacks().setStackInSlot(0, bracelet);
        var stack = core ? ModItems.core(ContentSpells.RIPPLE, false) : ItemStack.EMPTY;
        if (core) stack.setCount(2);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack); player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        Mana.set(player, 1000); resolves = 0; endings.clear();
    }
    private void releaseCore() {
        var stack = player.getMainHandItem();
        stack.getItem().releaseUsing(stack, player.serverLevel(), player, 71999);
    }

    // Mirror game input ordering, without invoking the production cancellation handlers directly.
    private static void rightPress(Minecraft mc) {
        var event = NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_RIGHT, GLFW.GLFW_PRESS, 0));
        if (!event.isCanceled()) {
            mc.options.keyUse.setDown(true);
            NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Post(GLFW.GLFW_MOUSE_BUTTON_RIGHT, GLFW.GLFW_PRESS, 0));
            use(mc);
        }
    }
    private static void rightRelease(Minecraft mc) {
        NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_RIGHT, GLFW.GLFW_RELEASE, 0));
        mc.options.keyUse.setDown(false);
        NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Post(GLFW.GLFW_MOUSE_BUTTON_RIGHT, GLFW.GLFW_RELEASE, 0));
    }
    private static void use(Minecraft mc) { ((MinecraftUseAccessor) mc).cube_tale_magic_lib$startUseItem(); }
    private static void key(Minecraft mc, int action) {
        var mapping = CastInputClient.CAST;
        mapping.setDown(action != GLFW.GLFW_RELEASE);
        if (action != GLFW.GLFW_RELEASE) KeyMapping.click(mapping.getKey());
        NeoForge.EVENT_BUS.post(new InputEvent.Key(mapping.getKey().getValue(), 0, action, 0));
    }
    private static void releaseAll(Minecraft mc) { rightRelease(mc); key(mc, GLFW.GLFW_RELEASE); }

    boolean tick(ServerPlayer player) {
        this.player = player;
        if (index >= steps.size()) return true;
        var step = steps.get(index);
        try {
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 180) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + step.name(), false, error);
            throw new AssertionError("Tap channel input step failed: " + step.name(), error);
        }
        return index >= steps.size();
    }
    void clientTick(Minecraft mc) {
        if (player == null || clientProbe == null || mc.player == null) return;
        mc.player.setYRot(0); mc.player.setXRot(-45);
        mc.hitResult = BlockHitResult.miss(mc.player.getEyePosition(), Direction.UP, mc.player.blockPosition());
        Probe probe = clientProbe;
        if (++probeTicks >= 5) {
            probe.body().accept(mc); probeTicks = 0; clientProbe = null;
        }
    }
}
