package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.client.codex.SpellCodexPage;
import com.xxttcrystal.cube_tale_magic_lib.client.codex.SpellCodexScreen;
import com.xxttcrystal.cube_tale_magic_lib.client.learning.SpellLearningPage;
import com.xxttcrystal.cube_tale_magic_lib.compat.jei.SpellDisplay;
import com.xxttcrystal.cube_tale_magic_lib.compat.jei.SpellJeiPlugin;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.registry.Spells;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudyData;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import mezz.jei.api.gui.widgets.IRecipeWidget;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

/** JEI spell displays only. No spell is cast and no unrelated regression suite is run. */
public final class JeiSpellSmokeClient {
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private final List<Step> steps = new ArrayList<>();
    private final String world = "jei-spells-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private boolean languageSet, requested, finished;
    private int index, ticks, setupTicks, originalGuiScale;
    private SpellStudy.Tree originalTree;
    private SpellStudy.Tree originalServerTree;
    private Map<ResourceLocation, SpellStudyData.Method> originalMethods;
    private List<List<String>> unrevealedGroups;
    private String originalFilter;
    private Object jeiHeightSetting;
    private Integer originalJeiHeight;

    private record Step(String name, BooleanSupplier body) {}

    public JeiSpellSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitTicks(int count) { steps.add(new Step("wait " + count, () -> ticks >= count)); }
    private void until(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private static IJeiRuntime runtime() { return SpellJeiPlugin.runtime(); }

    private void buildSteps() {
        until("JEI plugin runtime and study instructions loaded", () -> runtime() != null
                && !SpellStudy.client().entries().isEmpty() && !SpellStudy.clientMethods().isEmpty());
        once("prepare survival viewer", () -> {
            var mc = Minecraft.getInstance();
            originalGuiScale = mc.options.guiScale().get();
            resize(2);
            mc.getToasts().clear();
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                for (var id : Spells.REGISTRY.keySet()) SpellKnowledge.forget(player, id);
                SpellStudy.sendProgress(player);
            });
        });
        until("survival knowledge synced", () -> !Minecraft.getInstance().player.getAbilities().instabuild
                && !SpellKnowledge.knows(Minecraft.getInstance().player, ContentSpells.LIFE_BLOOM.getId()));
        once("JEI registration and recipe lookup", this::verifyRegistry);
        once("real public learning data matches server advancement groups", this::verifyMethods);
        once("open JEI item display", () -> {
            originalFilter = runtime().getIngredientFilter().getFilterText();
            runtime().getIngredientFilter().setFilterText("");
            Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player));
        });
        waitTicks(4);
        once("all automatic spell items pass visible ingredient filter", () -> {
            var filtered = runtime().getIngredientFilter().getFilteredItemStacks();
            boolean complete = Spells.REGISTRY.holders().allMatch(holder -> List.of(ModItems.SPELL_CODEX.get(),
                    ModItems.SPELL_CORE.get(), ModItems.ENCHANTED_SPELL_CORE.get()).stream().allMatch(item -> filtered.stream().anyMatch(
                            stack -> ItemStack.isSameItemSameComponents(stack, ModItems.withSpell(item, holder, max(holder))))));
            check("every automatic spell variant passes JEI display filter", complete, filtered.size());
            runtime().getIngredientFilter().setFilterText("法术图鉴");
        });
        waitTicks(4);
        once("JEI spell book list screenshot", () -> {
            shot("jei-book-list.png");
            runtime().getIngredientFilter().setFilterText("");
        });
        once("open learning source", () -> show(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), true));
        waitTicks(4);
        once("source opens learning category", () -> {
            verifyOpen(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), SpellJeiPlugin.LEARNING);
            shot("jei-learning-real-gui2.png");
        });
        once("install narrow server-side unpaid reveal fixture", this::installServerFixture);
        until("real data and progress payloads arrive", () -> SpellStudy.client().entry(ContentSpells.LIFE_BLOOM.getId())
                .map(e -> e.revealCost().isPresent()).orElse(false)
                && SpellStudy.clientProgress().containsKey(ContentSpells.LIFE_BLOOM.getId())
                && !SpellStudy.clientProgress().get(ContentSpells.LIFE_BLOOM.getId()).conditionsVisible());
        once("real sync exposes complete instructions independently of unpaid progress", () -> {
            var progress = SpellStudy.clientProgress().get(ContentSpells.LIFE_BLOOM.getId());
            var method = SpellStudy.clientMethods().get(ContentSpells.LIFE_BLOOM.getId());
            check("server progress keeps paid reveal gate closed", !progress.conditionsVisible() && progress.criteria().isEmpty(), progress);
            check("real payload still syncs complete public learning groups", !unrevealedGroups.isEmpty()
                    && method.requirements().equals(unrevealedGroups), method);
            show(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), true);
        });
        waitTicks(4);
        once("real unpaid reveal screenshot", () -> {
            shot("jei-learning-server-unrevealed.png");
            restoreServerFixture();
        });
        until("server fixture restoration synced", () -> SpellStudy.client().entry(ContentSpells.LIFE_BLOOM.getId())
                .map(e -> e.revealCost().isEmpty()).orElse(false)
                && SpellStudy.clientProgress().containsKey(ContentSpells.LIFE_BLOOM.getId())
                && SpellStudy.clientProgress().get(ContentSpells.LIFE_BLOOM.getId()).conditionsVisible());
        once("install client-only unrevealed long method fixture", this::installFixture);
        once("open unrevealed fixture", () -> show(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), true));
        waitTicks(4);
        once("unpaid reveal does not hide JEI instructions", () -> {
            var entry = SpellStudy.client().entry(ContentSpells.LIFE_BLOOM.getId()).orElseThrow();
            check("viewer has not paid reveal cost", !SpellStudy.conditionsVisible(Minecraft.getInstance().player, entry), "");
            var method = SpellStudy.clientMethods().get(entry.spell());
            check("all 36 public AND groups and both OR alternatives present", method.requirements().size() == 36
                    && method.requirements().getFirst().size() == 2, method);
            check("learning page is attached to real JEI layout", study() != null, "");
            Object layout = call(study(), "layout");
            check("learning page builds all public criteria without reveal payment", ((List<?>) call(layout, "rows")).size() >= 36,
                    call(layout, "rows"));
            String shown = learningText(study());
            check("learning renderer includes both OR alternatives and final AND condition", shown.contains("第一种学习方法")
                    && shown.contains("另一种学习方法") && shown.replaceAll("\\s+", "").contains("专项学习条件36"), shown);
            evidence.put("fixtureRequirements", method.requirements());
            shot("jei-learning-unrevealed-top.png");
        });
        once("learning long text scroll", () -> {
            var page = study();
            check("learning content scroll is accepted through JEI input coordinates", scrollPage(210, 100, -10000), "");
            check("learning long text reaches positive scroll", ((Number) field(page, "scroll")).doubleValue() > 0, field(page, "scroll"));
            double bottom = ((Number) field(page, "scroll")).doubleValue();
            page.mouseScrolled(210, 100, -10000);
            check("learning scroll clamps at bottom", ((Number) field(page, "scroll")).doubleValue() == bottom, field(page, "scroll"));
        });
        waitTicks(3);
        once("learning bottom screenshot", () -> shot("jei-learning-unrevealed-bottom.png"));
        once("parent click opens its learning source", () -> {
            study().mouseScrolled(210, 100, 10000);
            navigateParent(ContentSpells.FIREBALL.getId());
        });
        waitTicks(3);
        once("first prerequisite source", () -> {
            verifyOpen(ContentSpells.FIREBALL, min(ContentSpells.FIREBALL), SpellJeiPlugin.LEARNING);
            shot("jei-learning-parent.png");
            navigateParent(ContentSpells.MAGIC_MISSILE.getId());
        });
        waitTicks(3);
        once("recursive prerequisite source", () -> {
            verifyOpen(ContentSpells.MAGIC_MISSILE, min(ContentSpells.MAGIC_MISSILE), SpellJeiPlugin.LEARNING);
            shot("jei-learning-recursive-parent.png");
            call(runtime().getRecipesGui(), "back");
        });
        waitTicks(3);
        once("JEI back returns to parent", () -> {
            verifyOpen(ContentSpells.FIREBALL, min(ContentSpells.FIREBALL), SpellJeiPlugin.LEARNING);
            call(runtime().getRecipesGui(), "back");
        });
        waitTicks(3);
        once("JEI back returns to original source", () -> {
            verifyOpen(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), SpellJeiPlugin.LEARNING);
            shot("jei-learning-back.png");
        });
        once("learning GUI scale four", () -> resize(4));
        waitTicks(4);
        once("learning GUI4 layout", () -> { panelFits("learning", 4); shot("jei-learning-gui4.png"); });
        once("scaled learning scroll input", () -> {
            check("scaled JEI learning scroll handled", scrollPage(210, 100, -10000), "");
            check("scaled learning scroll reaches bottom", ((Number) field(study(), "scroll")).doubleValue() > 0, field(study(), "scroll"));
        });
        waitTicks(3);
        once("scaled learning bottom and parent input", () -> {
            shot("jei-learning-scrolled-gui4.png");
            study().mouseScrolled(210, 100, 10000);
            navigateParent(ContentSpells.FIREBALL.getId());
        });
        waitTicks(3);
        once("scaled parent navigation", () -> {
            verifyOpen(ContentSpells.FIREBALL, min(ContentSpells.FIREBALL), SpellJeiPlugin.LEARNING);
            shot("jei-learning-parent-gui4.png");
            call(runtime().getRecipesGui(), "back");
        });
        waitTicks(3);
        once("scaled prerequisite back", () -> verifyOpen(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), SpellJeiPlugin.LEARNING));
        once("open maximum-level use", () -> {
            restoreFixture();
            show(ContentSpells.LIFE_BLOOM, max(ContentSpells.LIFE_BLOOM), false);
        });
        waitTicks(4);
        once("use opens exact-level shared codex", () -> {
            verifyOpen(ContentSpells.LIFE_BLOOM, max(ContentSpells.LIFE_BLOOM), SpellJeiPlugin.DETAILS);
            check("JEI codex uses exact focused book level", ((Number) field(codex(), "bookLevel")).intValue()
                    == max(ContentSpells.LIFE_BLOOM), field(codex(), "bookLevel"));
            panelFits("details", 4);
            shot("jei-details-registered-gui4.png");
        });
        once("scaled codex scroll input", () -> {
            codex().forceView(SpellText.Values.FORMULA);
            check("scaled JEI codex scroll handled", scrollPage(180, 120, -10000), "");
            check("scaled codex scroll reaches bottom", codex().descriptionScroll() > 0, codex().descriptionScroll());
        });
        waitTicks(3);
        once("scaled codex bottom screenshot", () -> {
            shot("jei-details-scrolled-gui4.png");
            codex().mouseScrolled(180, 120, 10000);
        });
        once("details GUI scale two", () -> resize(2));
        waitTicks(4);
        once("registered codex view", () -> {
            codex().forceView(SpellText.Values.REGISTERED);
            panelFits("details", 2);
        });
        waitTicks(3);
        once("registered screenshot and content identity", () -> {
            verifyCodex(SpellText.Values.REGISTERED);
            shot("jei-details-registered-gui2.png");
            codex().forceView(SpellText.Values.ACTUAL);
        });
        waitTicks(3);
        once("actual screenshot and content identity", () -> {
            verifyCodex(SpellText.Values.ACTUAL);
            shot("jei-details-actual.png");
            codex().forceView(SpellText.Values.FORMULA);
        });
        waitTicks(3);
        once("formula screenshot and content identity", () -> {
            verifyCodex(SpellText.Values.FORMULA);
            shot("jei-details-formula.png");
            var page = codex();
            check("description scroll ignores outside point", !page.mouseScrolled(30, 30, -10000), "");
            check("description scroll accepts text viewport through JEI input coordinates", scrollPage(180, 120, -10000), "");
            check("long description reaches positive scroll", page.descriptionScroll() > 0, page.descriptionScroll());
        });
        waitTicks(3);
        once("scrolled formula screenshot", () -> {
            shot("jei-details-formula-bottom.png");
            double scroll = codex().descriptionScroll();
            codex().mouseScrolled(180, 120, -10000);
            check("codex scroll clamps at bottom", codex().descriptionScroll() == scroll, codex().descriptionScroll());
            codex().mouseScrolled(180, 120, 10000);
            check("codex scroll returns to top", codex().descriptionScroll() == 0, codex().descriptionScroll());
            show(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), false);
        });
        waitTicks(3);
        once("minimum-level use keeps focused level", () -> {
            verifyOpen(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), SpellJeiPlugin.DETAILS);
            check("minimum-level codex state is exact", ((Number) field(codex(), "bookLevel")).intValue()
                    == min(ContentSpells.LIFE_BLOOM), field(codex(), "bookLevel"));
            shot("jei-details-min-level.png");
        });
        once("set JEI minimum recipe window height", () -> {
            try {
                Object configs = Class.forName("mezz.jei.common.Internal").getMethod("getClientConfigs").invoke(null);
                jeiHeightSetting = call(call(configs, "getClientConfig"), "maxRecipeGuiHeight");
                originalJeiHeight = ((Number) configValue("get", null)).intValue();
                configValue("set", 175);
                call(runtime().getRecipesGui(), "updateSize");
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        });
        waitTicks(4);
        once("minimum JEI details viewport", () -> {
            check("JEI recipe window is at minimum height 175", ((Number) call(field(runtime().getRecipesGui(), "area"), "getHeight")).intValue() == 175,
                    call(field(runtime().getRecipesGui(), "area"), "getHeight"));
            panelFits("minimumDetails", 2);
            shot("jei-details-minimum-window.png");
            show(ContentSpells.LIFE_BLOOM, min(ContentSpells.LIFE_BLOOM), true);
        });
        waitTicks(4);
        once("minimum JEI learning viewport", () -> {
            panelFits("minimumLearning", 2);
            shot("jei-learning-minimum-window.png");
        });
    }

    private void verifyRegistry() {
        var manager = runtime().getIngredientManager();
        var helper = manager.getIngredientHelper(VanillaTypes.ITEM_STACK);
        List<Item> items = List.of(ModItems.SPELL_CODEX.get(), ModItems.SPELL_CORE.get(), ModItems.ENCHANTED_SPELL_CORE.get());
        var all = manager.getAllIngredients(VanillaTypes.ITEM_STACK);
        var identities = new HashSet<Object>();
        int spells = Spells.REGISTRY.size();
        for (var holder : Spells.REGISTRY.holders().toList()) {
            for (var item : items) {
                var highest = ModItems.withSpell(item, holder, max(holder));
                check("JEI contains highest-level " + highest.getHoverName().getString(), all.stream().anyMatch(stack ->
                        ItemStack.isSameItemSameComponents(stack, highest)), holder.key().location());
                check("ingredient identity distinct " + item + " / " + holder.key().location(),
                        identities.add(helper.getUid(highest, UidContext.Ingredient)), "");
                if (min(holder) != max(holder)) {
                    var lowest = ModItems.withSpell(item, holder, min(holder));
                    check("ingredient level identity distinct " + item + " / " + holder.key().location(),
                            !helper.getUid(lowest, UidContext.Ingredient).equals(helper.getUid(highest, UidContext.Ingredient)), "");
                    check("recipe identity groups levels " + item + " / " + holder.key().location(),
                            helper.getUid(lowest, UidContext.Recipe).equals(helper.getUid(highest, UidContext.Recipe)), "");
                }
            }
            for (int level : new HashSet<>(List.of(min(holder), max(holder)))) {
                for (boolean learning : List.of(true, false)) {
                    var type = learning ? SpellJeiPlugin.LEARNING : SpellJeiPlugin.DETAILS;
                    var focus = focus(holder, level, learning);
                    var recipes = runtime().getRecipeManager().createRecipeLookup(type).limitFocus(List.of(focus)).get().toList();
                    check("exact spell lookup " + holder.key().location() + " / " + level + " / " + type.getUid(),
                            recipes.size() == 1 && recipes.getFirst().spell().value() == holder.value(), recipes);
                    var wrong = runtime().getRecipeManager().createRecipeLookup(type)
                            .limitFocus(List.of(focus(holder, level, !learning))).get().count();
                    check("source/use direction " + holder.key().location() + " / " + level + " / " + type.getUid(), wrong == 0, wrong);
                    var category = runtime().getRecipeManager().getRecipeCategory(type);
                    var group = runtime().getJeiHelpers().getFocusFactory().createFocusGroup(List.of(focus));
                    var display = new SpellDisplay(holder);
                    var layout = runtime().getRecipeManager().createRecipeLayoutDrawable(category, display, group).orElseThrow();
                    check("exact focused display level " + holder.key().location() + " / " + level + " / " + type.getUid(),
                            ModItems.spellLevel(display.book((IFocusGroup) field(layout, "focuses"))) == level, display.book(group));
                    if (!learning) {
                        call(layout, "ensureRecipeExtrasAreCreated");
                        var page = (SpellCodexPage) field(pageWidget(layout), "codex");
                        check("exact focused codex renderer level " + holder.key().location() + " / " + level,
                                ((Number) field(page, "bookLevel")).intValue() == level, field(page, "bookLevel"));
                    }
                }
            }
        }
        check("all spell ingredient identities preserved", identities.size() == spells * 3, identities.size());
        for (var type : List.of(SpellJeiPlugin.LEARNING, SpellJeiPlugin.DETAILS)) {
            check("registered category discovered " + type.getUid(), runtime().getRecipeManager().getRecipeCategory(type) != null, "");
            check("one display per spell " + type.getUid(), runtime().getRecipeManager().createRecipeLookup(type).get().count() == spells, spells);
        }
        evidence.put("registeredSpells", spells);
        evidence.put("distinctSpellIngredients", identities.size());
    }

    private void verifyMethods() {
        for (var entry : SpellStudy.client().entries().values()) {
            var method = SpellStudy.clientMethods().get(entry.spell());
            check("public method synced " + entry.spell(), method != null, "");
            if (entry.requirement().isEmpty() || method == null) continue;
            var holder = Minecraft.getInstance().getSingleplayerServer().getAdvancements().get(entry.requirement().get());
            check("advancement existence synced " + entry.spell(), method.advancementPresent() == (holder != null), method);
            if (holder != null) check("complete AND/OR groups synced " + entry.spell(), method.requirements().equals(
                    holder.value().requirements().requirements()), method);
        }
    }

    private void installFixture() {
        originalTree = SpellStudy.client();
        originalMethods = SpellStudy.clientMethods();
        var entries = new LinkedHashMap<>(originalTree.entries());
        var methods = new LinkedHashMap<>(originalMethods);
        List<ResourceLocation> ids = List.of(ContentSpells.LIFE_BLOOM.getId(), ContentSpells.FIREBALL.getId(), ContentSpells.MAGIC_MISSILE.getId());
        var groups = new ArrayList<List<String>>();
        groups.add(List.of("专项条件一：第一种学习方法", "专项条件一：另一种学习方法"));
        for (int i = 2; i <= 36; i++) groups.add(List.of("专项学习条件 " + i + "：这段说明用于验证未支付观测代价时完整显示与长文本滚动。"));
        for (int i = 0; i < ids.size(); i++) {
            var old = entries.get(ids.get(i));
            entries.put(ids.get(i), new SpellStudyData.Entry(old.spell(), old.page(), old.x(), old.y(),
                    i + 1 < ids.size() ? List.of(ids.get(i + 1)) : List.of(),
                    Optional.of(ResourceLocation.fromNamespaceAndPath("jei_smoke", "requirement_" + i)), false,
                    Optional.of(new SpellStudyData.RevealCost(List.of(new SpellStudyData.ItemCost(Items.DIAMOND, 64)), 30, 500)), false, old.alsoOn()));
            methods.put(ids.get(i), new SpellStudyData.Method(i == 0 ? groups : List.of(List.of("无需施放法术的前置跳转专项")), true));
        }
        setStatic(SpellStudy.class, "client", new SpellStudy.Tree(Map.copyOf(entries), originalTree.pages()));
        setStatic(SpellStudy.class, "clientMethods", Map.copyOf(methods));
    }

    private void installServerFixture() {
        var mc = Minecraft.getInstance();
        unrevealedGroups = SpellStudy.clientMethods().get(ContentSpells.LIFE_BLOOM.getId()).requirements();
        mc.getSingleplayerServer().executeBlocking(() -> {
            originalServerTree = SpellStudy.server();
            var entries = new LinkedHashMap<>(originalServerTree.entries());
            var old = entries.get(ContentSpells.LIFE_BLOOM.getId());
            if (old.revealCost().isPresent()) throw new AssertionError("Expected original entry without reveal cost");
            entries.put(old.spell(), new SpellStudyData.Entry(old.spell(), old.page(), old.x(), old.y(), old.parents(),
                    old.requirement(), old.autoLearn(), Optional.of(new SpellStudyData.RevealCost(
                    List.of(new SpellStudyData.ItemCost(Items.DIAMOND, 64)), 30, 500)), old.hidden(), old.alsoOn()));
            setStatic(SpellStudy.class, "server", new SpellStudy.Tree(Map.copyOf(entries), originalServerTree.pages()));
            syncStudyOnly();
        });
    }

    private void restoreServerFixture() {
        if (originalServerTree == null) return;
        Minecraft.getInstance().getSingleplayerServer().executeBlocking(() -> {
            setStatic(SpellStudy.class, "server", originalServerTree);
            originalServerTree = null;
            syncStudyOnly();
        });
    }

    /** Calls only this feature's existing payload flow, avoiding unrelated data-pack event subscribers. */
    private static void syncStudyOnly() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        try {
            Method method = SpellStudy.class.getDeclaredMethod("datapackSync", OnDatapackSyncEvent.class);
            method.setAccessible(true);
            method.invoke(null, new OnDatapackSyncEvent(server.getPlayerList(), server.getPlayerList().getPlayers().getFirst()));
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private void restoreFixture() {
        if (originalTree == null) return;
        setStatic(SpellStudy.class, "client", originalTree);
        setStatic(SpellStudy.class, "clientMethods", originalMethods);
        originalTree = null;
        originalMethods = null;
    }

    private static int min(Holder<Spell> spell) { return spell.value().properties().level(); }
    private static int max(Holder<Spell> spell) { return spell.value().properties().maxLevel(); }
    private static IFocus<ItemStack> focus(Holder<Spell> spell, int level, boolean learning) {
        return runtime().getJeiHelpers().getFocusFactory().createFocus(learning ? RecipeIngredientRole.OUTPUT : RecipeIngredientRole.INPUT,
                VanillaTypes.ITEM_STACK, ModItems.codex(spell, level));
    }
    private static void show(Holder<Spell> spell, int level, boolean learning) { runtime().getRecipesGui().show(focus(spell, level, learning)); }

    /** Reads JEI's existing public implementation getters; the production plugin only uses the public API. */
    private static IRecipeLayoutDrawable<?> activeLayout() {
        var mc = Minecraft.getInstance();
        Object layouts = call(runtime().getRecipesGui(), "getRecipeLayouts");
        for (int y = 1; y < mc.screen.height; y += 8) for (int x = 1; x < mc.screen.width; x += 8) {
            var under = (Optional<?>) call(layouts, "getRecipeLayoutUnderMouse", new Class<?>[]{double.class, double.class}, (double) x, (double) y);
            if (under.isPresent()) return (IRecipeLayoutDrawable<?>) call(under.get(), "getRecipeLayout");
        }
        throw new AssertionError("No actual JEI layout in visible recipes GUI");
    }

    private static Object pageWidget() {
        return pageWidget(activeLayout());
    }
    private static Object pageWidget(IRecipeLayoutDrawable<?> layout) {
        for (Object widget : (List<?>) field(layout, "allWidgets"))
            if (widget.getClass().getName().endsWith("SpellCategory$PageWidget")) return widget;
        throw new AssertionError("No spell page widget attached to actual JEI layout");
    }
    private static SpellLearningPage study() { return (SpellLearningPage) field(pageWidget(), "study"); }
    private static SpellCodexPage codex() { return (SpellCodexPage) field(pageWidget(), "codex"); }

    private static boolean scrollPage(int x, int y, double delta) {
        var layout = activeLayout();
        var area = layout.getRect();
        return layout.getInputHandler().handleMouseScrolled(area.getX() + x * pageScale(), area.getY() + pageY() + y * pageScale(), 0, delta);
    }

    private static int pageY() { return ((IRecipeWidget) pageWidget()).getPosition().y(); }
    private static double pageScale() { return ((Number) field(pageWidget(), "scale")).doubleValue(); }

    private static String learningText(SpellLearningPage page) {
        var result = new StringBuilder();
        for (Object row : (List<?>) call(call(page, "layout"), "rows")) {
            for (Object line : (List<?>) call(row, "lines")) {
                ((FormattedCharSequence) line).accept((position, style, codePoint) -> { result.appendCodePoint(codePoint); return true; });
            }
            result.append('\n');
        }
        return result.toString();
    }

    private void verifyOpen(Holder<Spell> spell, int level, RecipeType<SpellDisplay> type) {
        var layout = activeLayout();
        check("real JEI category " + type.getUid(), layout.getRecipeCategory().getRecipeType().equals(type), layout.getRecipeCategory().getRecipeType());
        check("real JEI spell " + spell.unwrapKey().orElseThrow().location(), layout.getRecipe() instanceof SpellDisplay display
                && display.spell().value() == spell.value(), layout.getRecipe());
        var group = (IFocusGroup) field(layout, "focuses");
        var stacks = group.getItemStackFocuses().map(focus -> focus.getTypedValue().getIngredient()).toList();
        check("real JEI focused level " + level, stacks.size() == 1 && ModItems.spellLevel(stacks.getFirst()) == level
                && ModItems.spellOf(stacks.getFirst()).filter(holder -> holder.value() == spell.value()).isPresent(), stacks);
    }

    private void navigateParent(ResourceLocation parent) {
        var page = study();
        var layout = activeLayout();
        for (int y = 0; y < SpellLearningPage.HEIGHT; y++) for (int x = 0; x < SpellLearningPage.WIDTH; x++) {
            if (page.parentAt(x, y).filter(parent::equals).isEmpty()) continue;
            var area = layout.getRect();
            // JEI uses mouse-down to simulate and mouse-up to execute the recipe input.
            double screenX = area.getX() + x * pageScale(), screenY = area.getY() + pageY() + y * pageScale();
            check("parent click simulation accepted " + parent, layout.getInputHandler().handleInput(screenX, screenY,
                    mouseInput(screenX, screenY, "PRESS")), "");
            check("parent simulation preserves current page " + parent, activeLayout().getRecipe().equals(layout.getRecipe()), "");
            check("parent click executes " + parent, layout.getInputHandler().handleInput(screenX, screenY,
                    mouseInput(screenX, screenY, "RELEASE")), "");
            return;
        }
        throw new AssertionError("No visible prerequisite target: " + parent);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static IJeiUserInput mouseInput(double x, double y, String phase) {
        try {
            Class phaseClass = Class.forName("mezz.jei.common.input.InputPhase");
            Object value = Enum.valueOf(phaseClass, phase);
            return (IJeiUserInput) Class.forName("mezz.jei.common.input.UserInput")
                    .getConstructor(InputConstants.Key.class, double.class, double.class, int.class, phaseClass)
                    .newInstance(InputConstants.Type.MOUSE.getOrCreate(0), x, y, 0, value);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private void verifyCodex(SpellText.Values view) {
        var page = codex();
        var spell = ContentSpells.LIFE_BLOOM.get();
        Object layout = call(page, "descriptionLayout", new Class<?>[]{Spell.class, SpellText.Values.class}, spell, view);
        // The ordinary codex screen must use this exact renderer at the same level and view.
        var screen = new SpellCodexScreen(ContentSpells.LIFE_BLOOM, -1, max(ContentSpells.LIFE_BLOOM));
        var ordinary = (SpellCodexPage) field(screen, "page");
        ordinary.forceView(view);
        Object normal = call(ordinary, "descriptionLayout", new Class<?>[]{Spell.class, SpellText.Values.class}, spell, view);
        check("JEI and ordinary codex content identical " + view, layout.equals(normal), layout + " / " + normal);
        check("rendered codex view " + view, field(page, "descriptionView") == view, field(page, "descriptionView"));
        evidence.put("codex" + view, String.valueOf(layout));
    }

    private void panelFits(String page, int scale) {
        var mc = Minecraft.getInstance();
        var rect = activeLayout().getRect();
        check(page + " GUI scale " + scale + " is active", mc.options.guiScale().get() == scale, mc.options.guiScale().get());
        check(page + " full category fits GUI " + scale, rect.getX() >= 0 && rect.getY() >= 0
                && rect.getX() + rect.getWidth() <= mc.screen.width && rect.getY() + rect.getHeight() <= mc.screen.height,
                rect + " / " + mc.screen.width + "x" + mc.screen.height);
        check(page + " rendered full page fits GUI " + scale, rect.getX() >= 0 && rect.getY() >= 0
                && rect.getX() + 256 * pageScale() <= mc.screen.width + 0.001
                && rect.getY() + pageY() + 180 * pageScale() <= mc.screen.height + 0.001,
                "rendered scale " + pageScale() + " / " + mc.screen.width + "x" + mc.screen.height);
        check(page + " rendered page stays inside category GUI " + scale, Math.ceil(256 * pageScale()) <= rect.getWidth()
                && pageY() + Math.ceil(180 * pageScale()) <= rect.getHeight(), "rendered scale " + pageScale());
        Object layouts = call(runtime().getRecipesGui(), "getRecipeLayouts");
        check(page + " entire page is inside JEI viewport GUI " + scale,
                (boolean) call(layouts, "isInsideViewport", new Class<?>[]{double.class, double.class},
                        rect.getX() + 1.0, rect.getY() + 1.0)
                && (boolean) call(layouts, "isInsideViewport", new Class<?>[]{double.class, double.class},
                        rect.getX() + rect.getWidth() - 1.0, rect.getY() + rect.getHeight() - 1.0), rect);
        Object guiArea = field(runtime().getRecipesGui(), "area");
        Object contentArea = call(runtime().getRecipesGui(), "getRecipeLayoutsArea", new Class<?>[]{guiArea.getClass()}, guiArea);
        int contentX = ((Number) call(contentArea, "getX")).intValue();
        int contentY = ((Number) call(contentArea, "getY")).intValue();
        int contentWidth = ((Number) call(contentArea, "getWidth")).intValue();
        int contentHeight = ((Number) call(contentArea, "getHeight")).intValue();
        check(page + " entire category fits actual JEI content rectangle GUI " + scale, rect.getX() >= contentX
                && rect.getY() >= contentY && rect.getX() + rect.getWidth() <= contentX + contentWidth
                && rect.getY() + rect.getHeight() <= contentY + contentHeight,
                "layout " + rect.getX() + "," + rect.getY() + "," + rect.getWidth() + "," + rect.getHeight()
                        + " / content " + contentX + "," + contentY + "," + contentWidth + "," + contentHeight);
        evidence.put(page + "Gui" + scale, Map.of("screen", mc.screen.width + "x" + mc.screen.height,
                "layout", rect.getX() + "," + rect.getY() + "," + rect.getWidth() + "," + rect.getHeight(), "pageScale", pageScale(),
                "content", contentX + "," + contentY + "," + contentWidth + "," + contentHeight));
    }

    private static Object field(Object owner, String name) {
        try { Field f = owner.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(owner); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static void setStatic(Class<?> owner, String name, Object value) {
        try { Field f = owner.getDeclaredField(name); f.setAccessible(true); f.set(null, value); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static Object call(Object owner, String name) { return call(owner, name, new Class<?>[0]); }
    private static Object call(Object owner, String name, Class<?>[] types, Object... args) {
        try { Method m = owner.getClass().getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(owner, args); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private Object configValue(String operation, Object value) {
        try {
            Class<?> type = Class.forName("net.mezzdev.config.api.value.IConfigValue");
            return operation.equals("get") ? type.getMethod("get").invoke(jeiHeightSetting)
                    : type.getMethod("set", Object.class).invoke(jeiHeightSetting, value);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private static void resize(int scale) { var mc = Minecraft.getInstance(); mc.options.guiScale().set(scale); mc.resizeDisplay(); }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("timeout at " + index);
            if (!languageSet && mc.getOverlay() == null && mc.screen != null) {
                languageSet = true;
                if (!mc.options.languageCode.equals("zh_cn")) {
                    mc.options.languageCode = "zh_cn";
                    mc.getLanguageManager().setSelected("zh_cn");
                    mc.reloadResourcePacks();
                    return;
                }
            }
            if (!requested && languageSet && mc.getOverlay() == null && mc.screen != null
                    && (mc.screen instanceof TitleScreen || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false; mc.options.hideGui = false; mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(81L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
            if (index == 0 && (mc.screen != null || ++setupTicks < 60)) return;
            if (index >= steps.size()) { finish(mc); return; }
            Step step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("step stuck: " + step.name());
        } catch (Throwable error) {
            check("client failure at step " + index + " " + (index < steps.size() ? steps.get(index).name() : "finish"), false, error);
            LogUtils.getLogger().error("JEI spell smoke failure", error);
            finish(mc);
        }
    }
    private void check(String name, boolean ok, Object detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name); entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", String.valueOf(detail));
        checks.add(entry);
        LogUtils.getLogger().info("JEI spell smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }
    private static void shot(String file) {
        var mc = Minecraft.getInstance();
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file));
        } catch (Exception error) { throw new IllegalStateException(error); }
    }
    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        restoreFixture();
        restoreServerFixture();
        if (originalJeiHeight != null) configValue("set", originalJeiHeight);
        if (originalFilter != null && runtime() != null) runtime().getIngredientFilter().setFilterText(originalFilter);
        if (requested && mc.level != null) resize(originalGuiScale);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", index >= steps.size() && !checks.isEmpty()
                && checks.stream().allMatch(c -> "passed".equals(c.get("status"))) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("steps", index + "/" + steps.size());
        report.put("checks", checks); report.put("evidence", evidence);
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("jei-spell-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("JEI spell smoke report", error); }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(); mc.stop();
    }
}
