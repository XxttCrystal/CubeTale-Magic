package com.xxttcrystal.cube_magic_content.dummy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Damage report of a training dummy, on the logical server. One round is the latest test with its detail entries;
 * ended rounds also leave a summary in the history. Time is server game ticks.
 * <p>Continuous rounds start on the first positive hit, end 5 s after the last hit (or manually) and are timed up to
 * the last hit. Timed rounds last the whole configured window. The DPS denominator is at least 1 s.
 */
public final class DummyReport {
    public static final int MAX_ENTRIES = 1000, HISTORY = 10, IDLE_TICKS = 100, TOP = 16;

    public record Entry(long tick, String attacker, boolean unknown, String type, String branch, double health, double absorbed) {
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("T", tick);
            tag.putString("A", attacker);
            tag.putBoolean("U", unknown);
            tag.putString("Ty", type);
            tag.putString("B", branch);
            tag.putDouble("H", health);
            tag.putDouble("Ab", absorbed);
            return tag;
        }

        static Entry load(CompoundTag tag) {
            return new Entry(tag.getLong("T"), tag.getString("A"), tag.getBoolean("U"), tag.getString("Ty"),
                    tag.getString("B"), tag.getDouble("H"), tag.getDouble("Ab"));
        }
    }

    static final class Attacker {
        String name;
        boolean unknown;
        double total;
        int hits;
    }

    static final class Round {
        long start, last, end = -1;
        boolean timed;
        int windowTicks;
        double health, absorbed, maxHit, best1;
        int hits;
        final Map<String, Double> branches = new LinkedHashMap<>(), types = new LinkedHashMap<>();
        final Map<String, Attacker> attackers = new LinkedHashMap<>();
        final List<Entry> entries = new ArrayList<>();
        /** Hits of the last 5 s as {tick, amount}; not saved. */
        final ArrayDeque<double[]> recent = new ArrayDeque<>();

        boolean ended() { return end >= 0; }

        double total() { return health + absorbed; }

        long duration(long now) { return Math.max(0, (ended() ? end : now) - start); }

        double seconds(long now) {
            if (timed && ended() && end - start >= windowTicks) return Math.max(1, windowTicks / 20.0);
            return Math.max(1, duration(now) / 20.0);
        }

        double recentSum(long now, int ticks) {
            double sum = 0;
            for (double[] hit : recent) if (hit[0] > now - ticks) sum += hit[1];
            return sum;
        }
    }

    private Round round;
    private final ArrayDeque<CompoundTag> history = new ArrayDeque<>();

    public boolean running() { return round != null && !round.ended(); }

    public int entryCount() { return round == null ? 0 : round.entries.size(); }

    /** Records one settled hit, starting a new round when none is running. */
    public void record(long now, DummyConfig config, String attackerKey, String attackerName, String type, String branch,
                       double health, double absorbed) {
        double amount = health + absorbed;
        if (!(amount > 0)) return;
        if (round != null && !round.ended() && round.timed && now >= round.start + round.windowTicks)
            stopAt(round.start + round.windowTicks);
        if (round == null || round.ended()) {
            round = new Round();
            round.start = now;
            round.timed = config.timed;
            round.windowTicks = config.windowSeconds * 20;
        }
        Round r = round;
        r.last = now;
        r.health += health;
        r.absorbed += absorbed;
        r.hits++;
        r.maxHit = Math.max(r.maxHit, amount);
        r.branches.merge(branch, amount, Double::sum);
        r.types.merge(type, amount, Double::sum);
        Attacker attacker = r.attackers.computeIfAbsent(attackerKey, k -> new Attacker());
        attacker.name = attackerName;
        attacker.unknown = attackerKey.isEmpty();
        attacker.total += amount;
        attacker.hits++;
        // The detail list is capped; totals above keep accumulating.
        if (r.entries.size() < MAX_ENTRIES)
            r.entries.add(new Entry(now - r.start, attackerName, attackerKey.isEmpty(), type, branch, health, absorbed));
        r.recent.addLast(new double[] {now, amount});
        while (!r.recent.isEmpty() && r.recent.peekFirst()[0] <= now - IDLE_TICKS) r.recent.removeFirst();
        r.best1 = Math.max(r.best1, r.recentSum(now, 20));
    }

    /** Ends a timed window or an idle continuous round. Returns true when the round ended. */
    public boolean tick(long now) {
        if (!running()) return false;
        if (round.timed ? now >= round.start + round.windowTicks : now - round.last >= IDLE_TICKS) {
            stopAt(round.timed ? round.start + round.windowTicks : round.last);
            return true;
        }
        return false;
    }

    /** Manual stop or a changed test condition: continuous rounds end at the last hit, timed ones now. */
    public boolean stop(long now) {
        if (!running()) return false;
        stopAt(round.timed ? Math.min(now, round.start + round.windowTicks) : round.last);
        return true;
    }

    private void stopAt(long end) {
        round.end = Math.max(round.start, end);
        history.addFirst(summary(round, round.end, false));
        while (history.size() > HISTORY) history.removeLast();
    }

    public void clear() {
        round = null;
        history.clear();
    }

    public CompoundTag summary(long now) {
        if (round == null) {
            CompoundTag empty = new CompoundTag();
            empty.putBoolean("Empty", true);
            return empty;
        }
        return summary(round, now, true);
    }

    private static CompoundTag summary(Round r, long now, boolean live) {
        CompoundTag tag = new CompoundTag();
        long at = r.ended() ? r.end : now;
        tag.putBoolean("Running", !r.ended());
        tag.putBoolean("Timed", r.timed);
        tag.putInt("Window", r.windowTicks / 20);
        tag.putLong("Duration", r.timed && r.ended() && r.end - r.start >= r.windowTicks ? r.windowTicks : r.duration(now));
        tag.putDouble("Health", r.health);
        tag.putDouble("Absorbed", r.absorbed);
        tag.putInt("Hits", r.hits);
        tag.putDouble("MaxHit", r.maxHit);
        tag.putDouble("Avg", r.total() / r.seconds(now));
        tag.putDouble("Best1", r.best1);
        if (live) {
            tag.putDouble("Last1", r.ended() ? 0 : r.recentSum(at, 20));
            tag.putDouble("Last5", r.ended() ? 0 : r.recentSum(at, 100) / 5);
            tag.putInt("Entries", r.entries.size());
        }
        tag.put("Branches", amounts(r.branches));
        tag.put("Types", amounts(r.types));
        ListTag attackers = new ListTag();
        r.attackers.values().stream().sorted(Comparator.comparingDouble((Attacker a) -> -a.total)).limit(TOP).forEach(a -> {
            CompoundTag e = new CompoundTag();
            e.putString("Name", a.name);
            e.putBoolean("Unknown", a.unknown);
            e.putDouble("V", a.total);
            e.putInt("Hits", a.hits);
            attackers.add(e);
        });
        tag.put("Attackers", attackers);
        return tag;
    }

    private static ListTag amounts(Map<String, Double> map) {
        ListTag list = new ListTag();
        map.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).forEach(e -> {
            CompoundTag t = new CompoundTag();
            t.putString("Id", e.getKey());
            t.putDouble("V", e.getValue());
            list.add(t);
        });
        return list;
    }

    public ListTag history() {
        ListTag list = new ListTag();
        history.forEach(list::add);
        return list;
    }

    /** Detail page; {@code size <= 0} returns every entry. */
    public ListTag entries(int page, int size) {
        ListTag list = new ListTag();
        if (round == null) return list;
        int from = size <= 0 ? 0 : (int)Math.min(round.entries.size(), (long)Math.max(0, page) * size);
        int to = size <= 0 ? round.entries.size() : (int)Math.min(round.entries.size(), (long)from + size);
        for (int i = from; i < to; i++) list.add(round.entries.get(i).save());
        return list;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("History", history());
        if (round != null) {
            Round r = round;
            CompoundTag t = new CompoundTag();
            t.putLong("Start", r.start);
            t.putLong("Last", r.last);
            t.putLong("End", r.end);
            t.putBoolean("Timed", r.timed);
            t.putInt("WindowTicks", r.windowTicks);
            t.putDouble("Health", r.health);
            t.putDouble("Absorbed", r.absorbed);
            t.putDouble("MaxHit", r.maxHit);
            t.putDouble("Best1", r.best1);
            t.putInt("Hits", r.hits);
            t.put("Branches", amounts(r.branches));
            t.put("Types", amounts(r.types));
            ListTag attackers = new ListTag();
            r.attackers.forEach((key, a) -> {
                CompoundTag e = new CompoundTag();
                e.putString("Key", key);
                e.putString("Name", a.name);
                e.putDouble("V", a.total);
                e.putInt("Hits", a.hits);
                attackers.add(e);
            });
            t.put("Attackers", attackers);
            t.put("Entries", entries(0, 0));
            tag.put("Round", t);
        }
        return tag;
    }

    /** A round still running in the save was interrupted by unloading or shutdown; it ends at its last hit. */
    public void load(CompoundTag tag) {
        clear();
        ListTag hist = tag.getList("History", Tag.TAG_COMPOUND);
        for (int i = 0; i < hist.size() && i < HISTORY; i++) history.addLast(hist.getCompound(i));
        if (!tag.contains("Round", Tag.TAG_COMPOUND)) return;
        CompoundTag t = tag.getCompound("Round");
        Round r = new Round();
        r.start = t.getLong("Start");
        r.last = t.getLong("Last");
        r.end = t.getLong("End");
        r.timed = t.getBoolean("Timed");
        r.windowTicks = Math.max(20, t.getInt("WindowTicks"));
        r.health = t.getDouble("Health");
        r.absorbed = t.getDouble("Absorbed");
        r.maxHit = t.getDouble("MaxHit");
        r.best1 = t.getDouble("Best1");
        r.hits = t.getInt("Hits");
        readAmounts(t.getList("Branches", Tag.TAG_COMPOUND), r.branches);
        readAmounts(t.getList("Types", Tag.TAG_COMPOUND), r.types);
        ListTag attackers = t.getList("Attackers", Tag.TAG_COMPOUND);
        for (int i = 0; i < attackers.size(); i++) {
            CompoundTag e = attackers.getCompound(i);
            Attacker a = new Attacker();
            a.name = e.getString("Name");
            a.unknown = e.getString("Key").isEmpty();
            a.total = e.getDouble("V");
            a.hits = e.getInt("Hits");
            r.attackers.put(e.getString("Key"), a);
        }
        ListTag entries = t.getList("Entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size() && i < MAX_ENTRIES; i++) r.entries.add(Entry.load(entries.getCompound(i)));
        round = r;
        if (!r.ended()) stopAt(r.last);
    }

    private static void readAmounts(ListTag list, Map<String, Double> into) {
        for (int i = 0; i < list.size(); i++) into.put(list.getCompound(i).getString("Id"), list.getCompound(i).getDouble("V"));
    }
}
