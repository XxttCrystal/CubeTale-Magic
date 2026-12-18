package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.client.learning.ObservatoryScreen;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Directory-only client checks. No spells are cast. A disposable survival world supplies real learned/unlearned
 * attachment state; client-only study data adds long categories, repeated placements, hidden and unsorted cases.
 * The original client tree and GUI scale are restored, including on failure.
 */
public final class ObservatoryDirectorySmokeClient {
    private static final int CATEGORY_COUNT = 24;
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private final List<Step> steps = new ArrayList<>();
    private final String world = "observatory-directory-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 240_000_000_000L;
    private boolean languageSet, requested, finished;
    private int index, ticks, setupTicks, originalGuiScale;
    private SpellStudy.Tree originalTree;
    private int savedPage;
    private ResourceLocation savedSelection;
    private double savedPanX, savedPanY;

    private record Step(String name, BooleanSupplier body) {}
    private record Row(int page, ResourceLocation spell, int y, int height) {}

    public ObservatoryDirectorySmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitTicks(int count) { steps.add(new Step("wait " + count, () -> ticks >= count)); }
    private void until(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }

    private void buildSteps() {
        once("prepare knowledge", () -> {
            var mc = Minecraft.getInstance();
            originalGuiScale = mc.options.guiScale().get();
            resize(4);
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                for (var id : Spells.REGISTRY.keySet()) SpellKnowledge.forget(player, id);
                SpellKnowledge.learn(player, ContentSpells.MAGIC_MISSILE.getId(), SpellKnowledge.LearnSource.API);
                SpellKnowledge.learn(player, ContentSpells.FIREBALL.getId(), SpellKnowledge.LearnSource.API);
            });
        });
        until("knowledge synced", () -> {
            var player = Minecraft.getInstance().player;
            return !player.getAbilities().instabuild
                    && SpellKnowledge.knows(player, ContentSpells.MAGIC_MISSILE.getId())
                    && SpellKnowledge.knows(player, ContentSpells.FIREBALL.getId())
                    && !SpellKnowledge.knows(player, ContentSpells.LIFE_BLOOM.getId())
                    && !SpellKnowledge.knows(player, ContentSpells.THUNDER_RUSH_FISTS.getId());
        });
        once("open real star chart", () -> {
            var mc = Minecraft.getInstance();
            mc.getToasts().clear();
            mc.setScreen(new ObservatoryScreen(BlockPos.ZERO));
            check("starts with star chart", !directoryOpen(), "");
            check("real study categories loaded", SpellStudy.client().pages().size() >= 7, SpellStudy.client().pages().size());
        });
        waitTicks(4);
        once("real star chart screenshot", () -> shot("directory-real-star-chart.png"));
        once("open real directory", () -> {
            toggleDirectory();
            check("left button opens directory", directoryOpen(), "");
            check("learned directory spell is green", colour(ContentSpells.MAGIC_MISSILE.getId()) == 0xFF7FE0A0,
                    Integer.toHexString(colour(ContentSpells.MAGIC_MISSILE.getId())));
            check("unlearned directory spell is grey", colour(ContentSpells.LIFE_BLOOM.getId()) == 0xFF92909C,
                    Integer.toHexString(colour(ContentSpells.LIFE_BLOOM.getId())));
            check("real categories all represented", rows().stream().filter(r -> r.spell() == null).count()
                    >= SpellStudy.client().pages().size(), rows().size());
        });
        waitTicks(4);
        once("real directory screenshot", () -> shot("directory-real-survival.png"));
        once("learn while directory remains open", () -> {
            var mc = Minecraft.getInstance();
            mc.getSingleplayerServer().execute(() -> SpellKnowledge.learn(
                    mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst(),
                    ContentSpells.LIFE_BLOOM.getId(), SpellKnowledge.LearnSource.API));
        });
        until("new learning syncs", () -> SpellKnowledge.knows(Minecraft.getInstance().player, ContentSpells.LIFE_BLOOM.getId()));
        once("learning colour updates without reopening", () -> {
            check("learning changes directory colour to green live", directoryOpen()
                    && colour(ContentSpells.LIFE_BLOOM.getId()) == 0xFF7FE0A0, "");
            var mc = Minecraft.getInstance();
            mc.getSingleplayerServer().execute(() -> SpellKnowledge.forget(
                    mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst(), ContentSpells.LIFE_BLOOM.getId()));
        });
        until("forgetting syncs", () -> !SpellKnowledge.knows(Minecraft.getInstance().player, ContentSpells.LIFE_BLOOM.getId()));
        once("forgetting colour updates without reopening", () -> check("forgetting changes directory colour to grey live",
                directoryOpen() && colour(ContentSpells.LIFE_BLOOM.getId()) == 0xFF92909C, ""));
        once("learn real distant spell and its parent", () -> {
            var mc = Minecraft.getInstance();
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                SpellKnowledge.learn(player, ContentSpells.THUNDER_RUSH_FISTS.getId(), SpellKnowledge.LearnSource.API);
                SpellKnowledge.learn(player, ContentSpells.GALE_LIGHTNING.getId(), SpellKnowledge.LearnSource.API);
            });
        });
        until("real distant learned state synced", () -> SpellKnowledge.knows(Minecraft.getInstance().player,
                ContentSpells.THUNDER_RUSH_FISTS.getId()) && SpellKnowledge.knows(Minecraft.getInstance().player,
                ContentSpells.GALE_LIGHTNING.getId()));
        once("real distant directory member", () -> {
            Row gale = rows().stream().filter(r -> ContentSpells.GALE_LIGHTNING.getId().equals(r.spell()))
                    .findFirst().orElseThrow();
            var entry = SpellStudy.client().entry(gale.spell()).orElseThrow();
            check("real gale lightning retains distant study placement", entry.x() == 50 && entry.y() == 0, entry);
            clickRow(gale);
            check("real gale directory click selects its category and spell", !directoryOpen()
                    && screen().page() == gale.page() && gale.spell().equals(screen().selected()), screen().selected());
            check("real gale directory click reaches x fifty", Math.abs(screen().panX() + 2749) < 0.001
                    && Math.abs(screen().panY() - 45) < 0.001, screen().panX() + ", " + screen().panY());
            centredClickable("real gale directory jump at GUI four", gale.spell());
            zeroDragPreservesPan("real distant node zero drag");
        });
        waitTicks(4);
        once("real distant node GUI four screenshot", () -> shot("directory-gale-far-gui-scale-4.png"));
        once("real distant node GUI two", () -> resize(2));
        waitTicks(4);
        once("real distant node GUI two screenshot", () -> {
            centredClickable("real gale directory jump at GUI two", ContentSpells.GALE_LIGHTNING.getId());
            shot("directory-gale-far-gui-scale-2.png");
        });
        once("restore GUI four after real distant node", () -> resize(4));
        once("restore hidden fixture spell knowledge", () -> {
            var mc = Minecraft.getInstance();
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                SpellKnowledge.forget(player, ContentSpells.THUNDER_RUSH_FISTS.getId());
                SpellKnowledge.forget(player, ContentSpells.GALE_LIGHTNING.getId());
            });
        });
        until("hidden fixture spell knowledge restored", () -> !SpellKnowledge.knows(Minecraft.getInstance().player,
                ContentSpells.THUNDER_RUSH_FISTS.getId()) && !SpellKnowledge.knows(Minecraft.getInstance().player,
                ContentSpells.GALE_LIGHTNING.getId()));
        once("install long directory fixture", () -> {
            originalTree = SpellStudy.client();
            setClientTree(fixture());
            Minecraft.getInstance().setScreen(new ObservatoryScreen(BlockPos.ZERO));
            toggleDirectory();
            var rows = rows();
            check("fixture includes every category plus unsorted", rows.stream().filter(r -> r.spell() == null).count() == CATEGORY_COUNT + 1,
                    rows.stream().filter(r -> r.spell() == null).count());
            check("unlearned hidden spell stays absent", rows.stream().noneMatch(r -> ContentSpells.THUNDER_RUSH_FISTS.getId().equals(r.spell())), "");
            check("learned hidden spell shown on each also_on page", rows.stream().filter(r -> ContentSpells.FIREBALL.getId().equals(r.spell())).count() == CATEGORY_COUNT, "");
            check("ordinary spell repeated per placement", rows.stream().filter(r -> ContentSpells.MAGIC_MISSILE.getId().equals(r.spell())).count() == CATEGORY_COUNT, "");
            check("unlearned visible spell shown", rows.stream().anyMatch(r -> ContentSpells.LIFE_BLOOM.getId().equals(r.spell())), "");
            check("spell without study entry appears in unsorted", rows.stream().anyMatch(r -> r.page() == CATEGORY_COUNT
                    && ContentSpells.ORBITING_SWORDS.getId().equals(r.spell())), "");
            int nextY = 0;
            boolean contiguous = true;
            for (Row row : rows) {
                contiguous &= row.y() == nextY && row.height() == (row.spell() == null ? 18 : 20);
                nextY += row.height();
            }
            check("category and spell rows have contiguous bounded layout", contiguous, rows);
            evidence.put("fixture", Map.of("categories", CATEGORY_COUNT, "rows", rows.size(), "height", nextY));
        });
        waitTicks(4);
        once("fixture top screenshot", () -> shot("directory-long-top.png"));
        once("scroll bounds and clipping", () -> {
            var s = screen();
            int left = left(), top = top();
            check("outside wheel is not consumed", !s.mouseScrolled(left + 325, top + 60, 0, -1), "");
            check("outside wheel preserves scroll", scroll() == 0, scroll());
            check("directory wheel is consumed", s.mouseScrolled(left + 40, top + 70, 0, -1), "");
            check("directory wheel advances content", scroll() > 0, scroll());
            double previous = scroll();
            check("header wheel is not consumed", !s.mouseScrolled(left + 40, top + 12, 0, -1), "");
            check("header wheel preserves directory scroll", scroll() == previous, scroll());
            check("clipped row above content cannot be clicked", !s.mouseClicked(left + 80, top + 21, 0) && directoryOpen(), "");
            check("former overflowing tabs outside panel do not respond", !s.mouseClicked(left + 335, top + 12, 0) && directoryOpen(), "");
            s.mouseScrolled(left + 40, top + 70, 0, -10000);
            double max = scroll();
            s.mouseScrolled(left + 40, top + 70, 0, -10000);
            check("scroll clamps at bottom", scroll() == max && max > 0, scroll());
            Row last = rows().getLast();
            check("last row reachable in content viewport", 26 + last.y() - scroll() >= 26
                    && 26 + last.y() + last.height() - scroll() <= 184.001, last + " / " + scroll());
        });
        waitTicks(4);
        once("fixture bottom screenshot", () -> shot("directory-long-bottom.png"));
        once("category click", () -> {
            Row category = rows().stream().filter(r -> r.page() == CATEGORY_COUNT && r.spell() == null).findFirst().orElseThrow();
            clickRow(category);
            check("category click returns to chart", !directoryOpen(), "");
            check("category click selects unsorted page", screen().page() == CATEGORY_COUNT, screen().page());
            check("category click clears selected spell", screen().selected() == null, screen().selected());
        });
        waitTicks(3);
        once("unsorted chart screenshot", () -> shot("directory-unsorted-category.png"));
        once("unsorted member click", () -> {
            toggleDirectory();
            scrollToBottom();
            Row spell = rows().stream().filter(r -> ContentSpells.ORBITING_SWORDS.getId().equals(r.spell())).findFirst().orElseThrow();
            clickRow(spell);
            check("unsorted member click selects spell", !directoryOpen()
                    && ContentSpells.ORBITING_SWORDS.getId().equals(screen().selected()), screen().selected());
            check("unsorted member click chooses unsorted page", screen().page() == CATEGORY_COUNT, screen().page());
        });
        once("known page member click", () -> {
            toggleDirectory();
            screen().mouseScrolled(left() + 40, top() + 70, 0, 10000);
            check("scroll clamps at top", scroll() == 0, scroll());
            Row life = rows().stream().filter(r -> r.page() == 0 && ContentSpells.LIFE_BLOOM.getId().equals(r.spell())).findFirst().orElseThrow();
            clickRow(life);
            check("unlearned member navigates without learning", !directoryOpen() && screen().page() == 0
                    && ContentSpells.LIFE_BLOOM.getId().equals(screen().selected())
                    && !SpellKnowledge.knows(Minecraft.getInstance().player, ContentSpells.LIFE_BLOOM.getId()), screen().selected());
            // LIFE_BLOOM fixture sits at (2, 0); these are the existing chart centre equations.
            check("member navigation centres node horizontally", Math.abs((8 + 26 + 2 * 56 + screen().panX() + 12) - 97) < 0.001, screen().panX());
            check("member navigation centres node vertically", Math.abs((22 + 26 + screen().panY() + 12) - 105) < 0.001, screen().panY());
        });
        once("also_on member uses clicked category", () -> {
            toggleDirectory();
            Row repeated = rows().stream().filter(r -> r.page() == CATEGORY_COUNT - 1
                    && ContentSpells.MAGIC_MISSILE.getId().equals(r.spell())).findFirst().orElseThrow();
            clickRow(repeated);
            check("also_on member opens the category that was clicked", !directoryOpen()
                    && screen().page() == CATEGORY_COUNT - 1
                    && ContentSpells.MAGIC_MISSILE.getId().equals(screen().selected()), screen().page());
            // Return to the unlearned member to retain the existing parent-link check below.
            toggleDirectory();
            Row life = rows().stream().filter(r -> r.page() == 0 && ContentSpells.LIFE_BLOOM.getId().equals(r.spell()))
                    .findFirst().orElseThrow();
            clickRow(life);
        });
        waitTicks(4);
        once("member chart screenshot", () -> shot("directory-unlearned-member-chart.png"));
        once("parent links survive directory navigation", () -> {
            var s = screen();
            int[] link = s.parentLinkCentre(ContentSpells.MAGIC_MISSILE.getId());
            check("parent link still rendered after directory jump", link != null, "");
            if (link != null) check("parent link still navigates", s.mouseClicked(link[0], link[1], 0)
                    && ContentSpells.MAGIC_MISSILE.getId().equals(s.selected()), s.selected());
            savedPage = s.page(); savedSelection = s.selected(); savedPanX = s.panX(); savedPanY = s.panY();
            toggleDirectory();
            toggleDirectory();
            check("directory toggle preserves chart page selection and pan", !directoryOpen()
                    && s.page() == savedPage && java.util.Objects.equals(s.selected(), savedSelection)
                    && s.panX() == savedPanX && s.panY() == savedPanY, "");
        });
        once("drag directory scrollbar", () -> {
            toggleDirectory();
            screen().mouseScrolled(left() + 40, top() + 70, 0, 10000);
            check("scrollbar thumb accepts click", screen().mouseClicked(left() + 307, top() + 28, 0), "");
            check("scrollbar thumb accepts drag", screen().mouseDragged(left() + 307, top() + 182, 0, 0, 154), "");
            screen().mouseReleased(left() + 307, top() + 182, 0);
            check("dragging scrollbar advances long directory", scroll() > 500 && directoryOpen(), scroll());
        });
        waitTicks(3);
        once("dragged scrollbar screenshot", () -> shot("directory-scrollbar-dragged.png"));
        once("GUI scale two", () -> resize(2));
        waitTicks(4);
        once("GUI scale two screenshot", () -> { panelFits(2); shot("directory-gui-scale-2.png"); });
        once("GUI scale four", () -> resize(4));
        waitTicks(4);
        once("GUI scale four screenshot", () -> { panelFits(4); shot("directory-gui-scale-4.png"); });
        once("install distant cardinal fixture", () -> {
            setClientTree(distantFixture());
            Minecraft.getInstance().setScreen(new ObservatoryScreen(BlockPos.ZERO));
            toggleDirectory();
            Row vertical = rows().stream().filter(r -> r.page() == 0
                    && ContentSpells.LIFE_BLOOM.getId().equals(r.spell())).findFirst().orElseThrow();
            clickRow(vertical);
            centredClickable("positive y fifty directory jump", vertical.spell());
            zeroDragPreservesPan("positive y fifty zero drag");
        });
        waitTicks(4);
        once("distant vertical GUI four screenshot", () -> shot("directory-far-vertical-gui-scale-4.png"));
        once("distant cardinal jumps", () -> {
            for (var id : List.of(ContentSpells.MAGIC_MISSILE.getId(), ContentSpells.FIREBALL.getId(),
                    ContentSpells.LIFE_BLOOM.getId(), ContentSpells.ORBITING_SWORDS.getId())) {
                check("distant cardinal jump finds " + id, screen().jumpTo(id), id);
                centredClickable("distant cardinal " + id, id);
                zeroDragPreservesPan("distant cardinal " + id + " zero drag");
            }
            check("jump to distant child for parent link", screen().jumpTo(ContentSpells.FIREBALL.getId()), "");
        });
        waitTicks(4);
        once("distant parent link", () -> {
            int[] link = screen().parentLinkCentre(ContentSpells.MAGIC_MISSILE.getId());
            check("distant parent link is rendered", link != null, "");
            if (link != null) {
                check("distant parent link click is handled", screen().mouseClicked(link[0], link[1], 0), "");
                check("distant parent link selects parent", ContentSpells.MAGIC_MISSILE.getId().equals(screen().selected()),
                        screen().selected());
                centredClickable("negative x fifty parent link jump", ContentSpells.MAGIC_MISSILE.getId());
            }
        });
        once("distant horizontal drag limits", () -> {
            check("prepare horizontal drag", screen().jumpTo(ContentSpells.FIREBALL.getId()), "");
            dragToLimit("positive horizontal drag reaches negative x fifty", 1_000_000, 0, ContentSpells.MAGIC_MISSILE.getId());
            dragToLimit("negative horizontal drag reaches positive x fifty", -1_000_000, 0, ContentSpells.FIREBALL.getId());
        });
        once("distant vertical drag limits", () -> {
            check("prepare vertical drag", screen().jumpTo(ContentSpells.LIFE_BLOOM.getId()), "");
            dragToLimit("positive vertical drag reaches negative y fifty", 0, 1_000_000, ContentSpells.ORBITING_SWORDS.getId());
            dragToLimit("negative vertical drag reaches positive y fifty", 0, -1_000_000, ContentSpells.LIFE_BLOOM.getId());
        });
        once("distant negative vertical GUI two", () -> {
            check("prepare negative vertical GUI two", screen().jumpTo(ContentSpells.ORBITING_SWORDS.getId()), "");
            resize(2);
        });
        waitTicks(4);
        once("distant negative vertical GUI two screenshot", () -> {
            centredClickable("negative y fifty at GUI two", ContentSpells.ORBITING_SWORDS.getId());
            shot("directory-far-negative-vertical-gui-scale-2.png");
        });
        once("integer extreme study coordinates", () -> {
            // One node per tree prevents huge offscreen prerequisite lines from reaching the renderer.
            for (int coordinate : new int[]{Integer.MAX_VALUE, Integer.MIN_VALUE}) {
                setClientTree(extremeFixture(coordinate));
                Minecraft.getInstance().setScreen(new ObservatoryScreen(BlockPos.ZERO));
                check("integer extreme jump finds " + coordinate, screen().jumpTo(ContentSpells.LIFE_BLOOM.getId()), "");
                centredClickable("integer extreme " + coordinate, ContentSpells.LIFE_BLOOM.getId());
                zeroDragPreservesPan("integer extreme " + coordinate + " zero drag");
            }
        });
        once("restore original study data", () -> {
            setClientTree(originalTree);
            check("original client study tree restored", SpellStudy.client() == originalTree, "");
            originalTree = null;
            resize(originalGuiScale);
            Minecraft.getInstance().setScreen(null);
        });
    }

    private static SpellStudy.Tree fixture() {
        List<SpellStudyData.Page> pages = new ArrayList<>();
        for (int i = 0; i < CATEGORY_COUNT; i++) pages.add(new SpellStudyData.Page(
                ResourceLocation.fromNamespaceAndPath("directory_smoke", "category_" + i),
                "专项分类 " + (i + 1) + "：长标题验证目录裁切", Optional.empty(), Optional.empty(), i));
        Map<ResourceLocation, SpellStudyData.Entry> entries = new LinkedHashMap<>();
        List<ResourceLocation> ids = List.of(ContentSpells.MAGIC_MISSILE.getId(), ContentSpells.FIREBALL.getId(),
                ContentSpells.LIFE_BLOOM.getId(), ContentSpells.THUNDER_RUSH_FISTS.getId());
        for (int i = 0; i < ids.size(); i++) {
            List<SpellStudyData.Placement> also = new ArrayList<>();
            for (int p = 1; p < pages.size(); p++) also.add(new SpellStudyData.Placement(pages.get(p).id(), i, 0));
            entries.put(ids.get(i), new SpellStudyData.Entry(ids.get(i), pages.getFirst().id(), i, 0,
                    i == 2 ? List.of(ContentSpells.MAGIC_MISSILE.getId()) : List.of(), Optional.empty(), false,
                    Optional.empty(), i == 1 || i == 3, also));
        }
        return new SpellStudy.Tree(Map.copyOf(entries), List.copyOf(pages));
    }

    private static SpellStudy.Tree distantFixture() {
        var page = new SpellStudyData.Page(ResourceLocation.fromNamespaceAndPath("directory_smoke", "distant_cardinals"),
                "专项分类：远坐标四向拖动", Optional.empty(), Optional.empty(), 0);
        Map<ResourceLocation, SpellStudyData.Entry> entries = new LinkedHashMap<>();
        List<ResourceLocation> ids = List.of(ContentSpells.MAGIC_MISSILE.getId(), ContentSpells.FIREBALL.getId(),
                ContentSpells.LIFE_BLOOM.getId(), ContentSpells.ORBITING_SWORDS.getId());
        int[][] positions = {{-50, 0}, {50, 0}, {0, 50}, {0, -50}};
        for (int i = 0; i < ids.size(); i++) entries.put(ids.get(i), new SpellStudyData.Entry(ids.get(i), page.id(),
                positions[i][0], positions[i][1], i == 1 ? List.of(ids.getFirst()) : List.of(), Optional.empty(), false,
                Optional.empty(), false, List.of()));
        return new SpellStudy.Tree(Map.copyOf(entries), List.of(page));
    }

    private static SpellStudy.Tree extremeFixture(int coordinate) {
        var page = new SpellStudyData.Page(ResourceLocation.fromNamespaceAndPath("directory_smoke", "integer_extreme"),
                "专项分类：整数极值坐标", Optional.empty(), Optional.empty(), 0);
        var id = ContentSpells.LIFE_BLOOM.getId();
        var entry = new SpellStudyData.Entry(id, page.id(), coordinate, coordinate, List.of(), Optional.empty(), false,
                Optional.empty(), false, List.of());
        return new SpellStudy.Tree(Map.of(id, entry), List.of(page));
    }

    private static ObservatoryScreen screen() { return (ObservatoryScreen) Minecraft.getInstance().screen; }
    private static int left() { return ((Number) field("left")).intValue(); }
    private static int top() { return ((Number) field("top")).intValue(); }
    private static boolean directoryOpen() { return (boolean) field("directoryOpen"); }
    private static double scroll() { return ((Number) field("directoryScroll")).doubleValue(); }

    private static Object field(String name) {
        try { Field f = ObservatoryScreen.class.getDeclaredField(name); f.setAccessible(true); return f.get(screen()); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static Object invoke(Object owner, String name, Class<?>[] types, Object... args) {
        try { Method m = owner.getClass().getDeclaredMethod(name, types); m.setAccessible(true); return m.invoke(owner, args); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static int colour(ResourceLocation id) {
        return (int) invoke(screen(), "directoryColour", new Class<?>[]{ResourceLocation.class}, id);
    }

    private static List<Row> rows() {
        var result = new ArrayList<Row>();
        for (Object row : (List<?>) invoke(screen(), "directoryRows", new Class<?>[0])) {
            result.add(new Row((int) invoke(row, "page", new Class<?>[0]),
                    (ResourceLocation) invoke(row, "spell", new Class<?>[0]), (int) invoke(row, "y", new Class<?>[0]),
                    (int) invoke(row, "height", new Class<?>[0])));
        }
        return result;
    }

    private static void setClientTree(SpellStudy.Tree tree) {
        try { Field f = SpellStudy.class.getDeclaredField("client"); f.setAccessible(true); f.set(null, tree); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    /** Uses the renderer's real coordinates, so a selected detail pane alone cannot make navigation pass. */
    private static int[] nodeCentre(ResourceLocation id) {
        for (Object node : (List<?>) screen().nodes()) {
            if (!id.equals(invoke(node, "spell", new Class<?>[0]))) continue;
            return new int[]{(int) invoke(screen(), "nodeX", new Class<?>[]{node.getClass()}, node) + 12,
                    (int) invoke(screen(), "nodeY", new Class<?>[]{node.getClass()}, node) + 12};
        }
        return null;
    }

    private void centredClickable(String name, ResourceLocation id) {
        int[] centre = nodeCentre(id);
        check(name + " node exists on current page", centre != null, id);
        if (centre == null) return;
        check(name + " node is centred", Math.abs(centre[0] - left() - 97) <= 1
                && Math.abs(centre[1] - top() - 105) <= 1, centre[0] + ", " + centre[1]);
        boolean visible = centre[0] - 12 >= left() + 9 && centre[0] + 12 <= left() + 186
                && centre[1] - 12 >= top() + 23 && centre[1] + 12 <= top() + 188;
        check(name + " full node is inside star viewport", visible, centre[0] + ", " + centre[1]);
        screen().select(null);
        check(name + " rendered node accepts click", screen().mouseClicked(centre[0], centre[1], 0)
                && id.equals(screen().selected()), screen().selected());
        evidence.put(name, Map.of("nodeCentre", List.of(centre[0], centre[1]), "pan", List.of(screen().panX(), screen().panY()),
                "guiScale", Minecraft.getInstance().options.guiScale().get()));
    }

    private void zeroDragPreservesPan(String name) {
        double x = screen().panX(), y = screen().panY();
        beginChartDrag(name);
        check(name + " accepts zero delta drag", screen().mouseDragged(left() + 175, top() + 175, 0, 0, 0), "");
        check(name + " preserves navigation pan", screen().panX() == x && screen().panY() == y,
                screen().panX() + ", " + screen().panY());
        screen().mouseReleased(left() + 175, top() + 175, 0);
    }

    private void beginChartDrag(String name) {
        check(name + " starts viewport drag", screen().mouseClicked(left() + 175, top() + 175, 0)
                && (boolean) field("dragging"), "");
    }

    private void dragToLimit(String name, double dx, double dy, ResourceLocation target) {
        beginChartDrag(name);
        check(name + " accepts large drag", screen().mouseDragged(left() + 175, top() + 175, 0, dx, dy), "");
        double x = screen().panX(), y = screen().panY();
        check(name + " pan remains finite", Double.isFinite(x) && Double.isFinite(y), x + ", " + y);
        check(name + " accepts repeated large drag", screen().mouseDragged(left() + 175, top() + 175, 0, dx, dy), "");
        check(name + " clamps at its limit", screen().panX() == x && screen().panY() == y,
                screen().panX() + ", " + screen().panY());
        check(name + " accepts zero delta at limit", screen().mouseDragged(left() + 175, top() + 175, 0, 0, 0), "");
        check(name + " zero delta preserves limit", screen().panX() == x && screen().panY() == y,
                screen().panX() + ", " + screen().panY());
        screen().mouseReleased(left() + 175, top() + 175, 0);
        centredClickable(name, target);
    }

    private void toggleDirectory() {
        check("directory button click handled", screen().mouseClicked(left() + 30, top() + 11, 0), "");
    }

    private void clickRow(Row row) {
        double target = Math.max(0, row.y() - 60);
        screen().mouseScrolled(left() + 40, top() + 70, 0, (scroll() - target) / 24.0);
        double y = top() + 26 + row.y() - scroll() + row.height() / 2.0;
        if (y < top() + 26 || y >= top() + 184) throw new AssertionError("Fixture row outside viewport: " + row + " / " + scroll());
        check("directory row click handled", screen().mouseClicked(left() + 60, y, 0), row);
    }

    private static void scrollToBottom() { screen().mouseScrolled(left() + 40, top() + 70, 0, -10000); }

    private static void resize(int scale) {
        var mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private void panelFits(int expectedScale) {
        check("requested GUI scale " + expectedScale + " is active", Minecraft.getInstance().options.guiScale().get() == expectedScale,
                Minecraft.getInstance().options.guiScale().get());
        evidence.put("guiScale" + expectedScale, screen().width + "x" + screen().height);
        check("panel fits GUI scale " + Minecraft.getInstance().options.guiScale().get(), left() >= 0 && top() >= 0
                && left() + 320 <= screen().width && top() + 196 <= screen().height, screen().width + "x" + screen().height);
        check("resize preserves open directory", directoryOpen(), "");
    }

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
            LogUtils.getLogger().error("Observatory directory smoke failure", error);
            finish(mc);
        }
    }

    private void check(String name, boolean ok, Object detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name); entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", String.valueOf(detail));
        checks.add(entry);
        LogUtils.getLogger().info("Directory smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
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
        if (originalTree != null) { setClientTree(originalTree); originalTree = null; }
        if (requested && mc.level != null) resize(originalGuiScale);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", index >= steps.size() && !checks.isEmpty()
                && checks.stream().allMatch(c -> "passed".equals(c.get("status"))) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("steps", index + "/" + steps.size());
        report.put("checks", checks); report.put("evidence", evidence);
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("observatory-directory-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Directory smoke report", error); }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(); mc.stop();
    }
}
