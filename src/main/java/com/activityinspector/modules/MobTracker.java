package com.activityinspector.modules;

import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.utils.player.ChatUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.ChunkPos;

import java.util.*;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Mob tracking for the Activity Inspector module. Tracks the mobs the server has sent your client: where they are, and how long each one has been standing in the same
 * chunk since you first saw it. Chunks with several mobs that have stayed put get a beam, and a chunk-sized plate that
 * follows your height so it comes down with you as you dig. Passive: it only reads entities the server already sent.
 *
 * Limits: the server only sends mobs that are near you (usually 48 to 128 blocks), so this cannot see mobs far away.
 * "How long" is measured from when you first saw the mob, not its true age.
 */
public class MobTracker {
    private final SettingGroup sgGeneral;
    private final SettingGroup sgRender;
    private final Setting<Boolean> enabled;
    private final Setting<Boolean> hostileMobs;
    private final Setting<Boolean> passiveMobs;
    private final Setting<Integer> minMobs;
    private final Setting<Integer> minSeconds;
    private final Setting<Integer> showDistance;
    private final Setting<Integer> maxBeams;
    private final Setting<Integer> forgetMinutes;
    private final Setting<Boolean> chat;
    private final Setting<Boolean> followY;
    private final Setting<Double> followOffset;
    private final Setting<Double> followSmoothing;
    private final Setting<Boolean> plate;
    private final Setting<Boolean> mobBoxes;
    private final Setting<Boolean> toSky;
    private final Setting<Integer> beamLength;
    private final Setting<Double> beamThickness;
    private final Setting<Boolean> fill;
    private final Setting<Integer> fillOpacity;
    private final Setting<Integer> oldAfterMinutes;
    private final Setting<Boolean> risingRings;
    private final Setting<Boolean> groundPulse;

    public MobTracker(Settings settings) {
        sgGeneral = settings.createGroup("Mob Activity");
        sgRender = settings.createGroup("Mob Render");

        enabled = sgGeneral.add(new BoolSetting.Builder()
            .name("mob-activity")
            .description("Track mobs: where they stand and for how long. Active chunks get a beam and a plate that follows your height.")
            .defaultValue(true)
            .build()
        );

        hostileMobs = sgGeneral.add(new BoolSetting.Builder()
        .name("mob-hostile-mobs")
        .description("Track zombies, skeletons, creepers and other hostile mobs.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        passiveMobs = sgGeneral.add(new BoolSetting.Builder()
        .name("mob-passive-mobs")
        .description("Track animals and villagers too.")
        .defaultValue(false)
        .visible(enabled::get)
        .build()
        );

        minMobs = sgGeneral.add(new IntSetting.Builder()
        .name("mob-min-mobs")
        .description("Most mobs seen in one chunk at once before it counts as active.")
        .defaultValue(3)
        .range(1, 100)
        .sliderRange(1, 20)
        .visible(enabled::get)
        .build()
        );

        minSeconds = sgGeneral.add(new IntSetting.Builder()
        .name("mob-min-seconds")
        .description("How long at least one mob must have stayed in the chunk. Filters out mobs just walking through.")
        .defaultValue(20)
        .range(0, 3600)
        .sliderRange(0, 300)
        .visible(enabled::get)
        .build()
        );

        showDistance = sgGeneral.add(new IntSetting.Builder()
        .name("mob-show-distance")
        .description("Only show beams within this many chunks of you.")
        .defaultValue(12)
        .range(2, 64)
        .sliderRange(4, 32)
        .visible(enabled::get)
        .build()
        );

        maxBeams = sgGeneral.add(new IntSetting.Builder()
        .name("mob-max-beams")
        .description("Most active chunks shown at once.")
        .defaultValue(8)
        .range(1, 50)
        .sliderRange(1, 20)
        .visible(enabled::get)
        .build()
        );

        forgetMinutes = sgGeneral.add(new IntSetting.Builder()
        .name("mob-forget-minutes")
        .description("Keep a chunk's record this long after you last saw a mob in it.")
        .defaultValue(20)
        .range(1, 240)
        .sliderRange(1, 60)
        .visible(enabled::get)
        .build()
        );

        chat = sgGeneral.add(new BoolSetting.Builder()
        .name("mob-chat-alerts")
        .description("Print coordinates in chat when a chunk becomes active.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        followY = sgRender.add(new BoolSetting.Builder()
        .name("mob-follow-player-y")
        .description("The chunk plate sits at your height and comes down with you when you go lower. Off = it stays at the mobs' height.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        followOffset = sgRender.add(new DoubleSetting.Builder()
        .name("mob-follow-offset")
        .description("Blocks above (+) or below (-) you to draw the plate.")
        .defaultValue(-1)
        .sliderRange(-10, 10)
        .visible(() -> enabled.get() && followY.get())
        .build()
        );

        followSmoothing = sgRender.add(new DoubleSetting.Builder()
        .name("mob-follow-smoothing")
        .description("How quickly the plate catches up with you (1 = instantly).")
        .defaultValue(0.4)
        .min(0.02)
        .max(1)
        .sliderRange(0.05, 1)
        .visible(() -> enabled.get() && followY.get())
        .build()
        );

        plate = sgRender.add(new BoolSetting.Builder()
        .name("mob-chunk-plate")
        .description("Draw the whole chunk as a flat plate.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        mobBoxes = sgRender.add(new BoolSetting.Builder()
        .name("mob-boxes")
        .description("Outline each tracked mob in an active chunk.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        toSky = sgRender.add(new BoolSetting.Builder()
        .name("mob-beam-to-sky")
        .description("Run the beam up to the build limit.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        beamLength = sgRender.add(new IntSetting.Builder()
        .name("mob-beam-length")
        .description("Beam height in blocks when beam-to-sky is off.")
        .defaultValue(96)
        .range(4, 512)
        .sliderRange(16, 320)
        .visible(() -> enabled.get() && !toSky.get())
        .build()
        );

        beamThickness = sgRender.add(new DoubleSetting.Builder()
        .name("mob-beam-thickness")
        .description("Thickness of the beam in blocks.")
        .defaultValue(1.5)
        .min(0.1)
        .sliderRange(0.2, 30)
        .visible(enabled::get)
        .build()
        );

        fill = sgRender.add(new BoolSetting.Builder()
        .name("mob-fill")
        .description("Fill the beam and plate with a translucent color.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        fillOpacity = sgRender.add(new IntSetting.Builder()
        .name("mob-fill-opacity")
        .description("How solid the fill is.")
        .defaultValue(70)
        .range(0, 255)
        .sliderRange(10, 200)
        .visible(() -> enabled.get() && fill.get())
        .build()
        );

        oldAfterMinutes = sgRender.add(new IntSetting.Builder()
        .name("mob-old-after-minutes")
        .description("A mob that has stayed this long makes the beam fully red. Fresh activity is cyan.")
        .defaultValue(10)
        .range(1, 240)
        .sliderRange(1, 60)
        .visible(enabled::get)
        .build()
        );

        risingRings = sgRender.add(new BoolSetting.Builder()
        .name("mob-rising-rings")
        .description("Rings that travel up the beam.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );

        groundPulse = sgRender.add(new BoolSetting.Builder()
        .name("mob-ground-pulse")
        .description("Shockwave circles expanding across the plate.")
        .defaultValue(true)
        .visible(enabled::get)
        .build()
        );
    }

    private static final class MobRecord {
        final String type;
        ChunkPos chunk;
        long chunkSince;
        long lastSeen;

        MobRecord(String type, ChunkPos chunk, long tick) {
            this.type = type;
            this.chunk = chunk;
            this.chunkSince = tick;
            this.lastSeen = tick;
        }
    }

    private static final class Zone {
        final ChunkPos pos;
        int current;
        int peak;
        long mobTicks;
        long maxStay;
        long lastSeen;
        double avgY;
        boolean alerted;
        String oldestType = "mob";
        List<double[]> livePos = List.of();

        Zone(ChunkPos pos) {
            this.pos = pos;
        }
    }

    private static final class Live {
        int count;
        double sumY;
        long maxStay;
        String oldestType = "mob";
        final List<double[]> pos = new ArrayList<>();
    }

    private final Map<UUID, MobRecord> mobs = new HashMap<>();
    private final Map<ChunkPos, Zone> zones = new HashMap<>();
    private final List<Zone> hot = new ArrayList<>();
    private long tick;
    private double followedY;
    private boolean followInit;

    public boolean isEnabled() {
        return enabled.get();
    }

    public void clear() {
        clearAll();
    }

    private void clearAll() {
        mobs.clear();
        zones.clear();
        hot.clear();
        tick = 0;
        followInit = false;
    }

    /** Call every client tick while the owning module is active. */
    public void tick() {
        if (!enabled.get()) {
            if (!zones.isEmpty() || !mobs.isEmpty()) clearAll();
            return;
        }
        if (mc.world == null || mc.player == null) return;

        tick++;

        // Plate height: ease toward the player's feet so it comes down with them.
        double target = mc.player.getY() + followOffset.get();
        if (!followInit) {
            followedY = target;
            followInit = true;
        } else {
            followedY += (target - followedY) * followSmoothing.get();
        }

        Map<ChunkPos, Live> live = new HashMap<>();
        boolean wantHostile = hostileMobs.get();
        boolean wantPassive = passiveMobs.get();

        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof MobEntity) || e.isRemoved()) continue;

            boolean hostile = e instanceof HostileEntity;
            if (hostile ? !wantHostile : !wantPassive) continue;

            ChunkPos cp = new ChunkPos(Math.floorDiv((int) Math.floor(e.getX()), 16), Math.floorDiv((int) Math.floor(e.getZ()), 16));

            MobRecord rec = mobs.get(e.getUuid());
            if (rec == null) {
                rec = new MobRecord(e.getType().getName().getString(), cp, tick);
                mobs.put(e.getUuid(), rec);
            }
            rec.lastSeen = tick;
            if (!rec.chunk.equals(cp)) {
                rec.chunk = cp;
                rec.chunkSince = tick;
            }

            long stay = tick - rec.chunkSince;
            Live lv = live.computeIfAbsent(cp, k -> new Live());
            lv.count++;
            lv.sumY += e.getY();
            lv.pos.add(new double[]{e.getX(), e.getY(), e.getZ()});
            if (stay >= lv.maxStay) {
                lv.maxStay = stay;
                lv.oldestType = rec.type;
            }
        }

        for (Zone z : zones.values()) {
            z.current = 0;
            z.livePos = List.of();
        }

        for (Map.Entry<ChunkPos, Live> en : live.entrySet()) {
            Zone z = zones.computeIfAbsent(en.getKey(), Zone::new);
            Live lv = en.getValue();
            double y = lv.sumY / lv.count;

            z.current = lv.count;
            z.peak = Math.max(z.peak, lv.count);
            z.mobTicks += lv.count;
            z.avgY = z.lastSeen == 0 ? y : z.avgY + (y - z.avgY) * 0.1;
            if (lv.maxStay >= z.maxStay) {
                z.maxStay = lv.maxStay;
                z.oldestType = lv.oldestType;
            }
            z.lastSeen = tick;
            z.livePos = lv.pos;
        }

        if (tick % 100 == 0) {
            mobs.values().removeIf(r -> tick - r.lastSeen > 600);
            long forget = forgetMinutes.get() * 1200L;
            zones.values().removeIf(z -> tick - z.lastSeen > forget);
        }

        rebuildHot();
    }

    private void rebuildHot() {
        hot.clear();

        int pcx = Math.floorDiv((int) Math.floor(mc.player.getX()), 16);
        int pcz = Math.floorDiv((int) Math.floor(mc.player.getZ()), 16);
        long minStay = minSeconds.get() * 20L;

        for (Zone z : zones.values()) {
            if (z.peak < minMobs.get() || z.maxStay < minStay) continue;
            if (Math.max(Math.abs(z.pos.x - pcx), Math.abs(z.pos.z - pcz)) > showDistance.get()) continue;
            hot.add(z);

            if (!z.alerted) {
                z.alerted = true;
                if (chat.get()) {
                    ChatUtils.info("%s", String.format("Mob activity at %d, %d (%d mobs, oldest %s, y~%d)",
                        z.pos.x * 16 + 8, z.pos.z * 16 + 8, z.peak, formatTicks(z.maxStay), (int) z.avgY));
                }
            }
        }

        hot.sort((a, b) -> {
            int c = Long.compare(b.maxStay, a.maxStay);
            return c != 0 ? c : Integer.compare(b.peak, a.peak);
        });

        while (hot.size() > maxBeams.get()) hot.remove(hot.size() - 1);
    }

    /** Lines for the HUD: one per active chunk, longest stay first. */
    public List<String> getTopLines(int n) {
        List<String> out = new ArrayList<>();

        for (int i = 0; i < Math.min(n, hot.size()); i++) {
            Zone z = hot.get(i);
            double ago = (tick - z.lastSeen) / 20.0;
            out.add(String.format("%d, %d   %d %s   oldest %s   %s", z.pos.x * 16 + 8, z.pos.z * 16 + 8, z.current > 0 ? z.current : z.peak,
                z.current > 0 ? "now" : "peak", formatTicks(z.maxStay), z.current > 0 ? "live" : (int) ago + "s ago"));
        }

        return out;
    }

    public int getActiveCount() {
        return hot.size();
    }

    public int getTrackedMobs() {
        return mobs.size();
    }

    static String formatTicks(long ticks) {
        long s = ticks / 20;
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m " + (s % 60) + "s";
        return (s / 3600) + "h " + ((s % 3600) / 60) + "m";
    }

    /** Call from the owning module's render handler. */
    public void render(Render3DEvent event) {
        if (!enabled.get() || hot.isEmpty() || mc.player == null || mc.world == null) return;

        double time = System.nanoTime() / 1.0e9;
        int skyY = mc.world.getBottomY() + mc.world.getHeight();
        double hw = beamThickness.get() / 2;
        double oldTicks = oldAfterMinutes.get() * 1200.0;

        for (Zone z : hot) {
            double t = Math.min(1, z.maxStay / oldTicks);
            Color line = new Color((int) (70 + 185 * t), (int) (220 - 150 * t), (int) (230 - 170 * t), 255);

            double cx = z.pos.x * 16 + 8;
            double cz = z.pos.z * 16 + 8;
            double plateY = followY.get() ? followedY : z.avgY;
            double bottom = Math.min(plateY, z.avgY);
            double top = toSky.get() ? Math.max(skyY, bottom + 64) : bottom + beamLength.get();

            Fx.column(event.renderer, cx, cz, bottom, top, hw, line, fillOpacity.get(), fill.get(), time);
            if (risingRings.get()) Fx.risingRings(event.renderer, cx, cz, bottom, top, hw + 1.2, 4, line, time);

            if (plate.get()) {
                double x1 = z.pos.x * 16.0;
                double z1 = z.pos.z * 16.0;
                event.renderer.box(x1, plateY - 0.05, z1, x1 + 16, plateY + 0.05, z1 + 16,
                    Fx.alpha(line, fill.get() ? fillOpacity.get() : 0), line, fill.get() ? ShapeMode.Both : ShapeMode.Lines, 0);
            }
            if (groundPulse.get()) Fx.groundPulse(event.renderer, cx, plateY + 0.1, cz, line, time, 8);

            // Marker at the depth the mobs really are at, so you can see how far you are from them.
            Fx.polygon(event.renderer, cx, z.avgY, cz, 3, 4, time, line);

            if (mobBoxes.get()) {
                Color boxLine = new Color(line.r, line.g, line.b, 255);
                Color boxSide = new Color(line.r, line.g, line.b, fill.get() ? 50 : 0);
                for (double[] p : z.livePos) {
                    event.renderer.box(p[0] - 0.3, p[1], p[2] - 0.3, p[0] + 0.3, p[1] + 1.8, p[2] + 0.3, boxSide, boxLine,
                        fill.get() ? ShapeMode.Both : ShapeMode.Lines, 0);
                }
            }
        }
    }
}
