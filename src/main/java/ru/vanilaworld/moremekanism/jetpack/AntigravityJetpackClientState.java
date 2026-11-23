package ru.vanilaworld.moremekanism.jetpack;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class AntigravityJetpackClientState {

    public static final byte MODE_EVENT_NONE = 0;
    public static final byte MODE_EVENT_CREATIVE = 1;
    public static final byte MODE_EVENT_ELYTRA = 2;

    private static final Map<Integer, PlayerJetpackState> PLAYER_STATES = new ConcurrentHashMap<>();
    private static final List<MachRing> MACH_RINGS = new ArrayList<>();
    private static final List<ModePulse> MODE_PULSES = new ArrayList<>();

    private AntigravityJetpackClientState() {
    }

    public static void clear() {
        PLAYER_STATES.clear();
        synchronized (MACH_RINGS) {
            MACH_RINGS.clear();
        }
        synchronized (MODE_PULSES) {
            MODE_PULSES.clear();
        }
    }

    @Nullable
    public static PlayerJetpackState getPlayerState(int playerId) {
        return PLAYER_STATES.get(playerId);
    }

    public static Map<Integer, PlayerJetpackState> allPlayerStates() {
        return PLAYER_STATES;
    }

    public static void onStateSync(int playerId, boolean hovering, boolean boosting, byte modeEvent,
                                   double px, double py, double pz) {
        PlayerJetpackState state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerJetpackState());
        boolean wasBoosting = state.boosting;
        state.hovering = hovering;
        state.boosting = boosting;
        state.syncedFromServer = true;

        if (!wasBoosting && boosting) {
            state.pendingBoostIgniteSound = true;
        }

        if (modeEvent != MODE_EVENT_NONE) {
            boolean isCreative = (modeEvent == MODE_EVENT_CREATIVE);
            state.modeFlash = 1.0f;
            state.modeFlashCreative = isCreative;
            state.pendingModeSound = modeEvent;
            synchronized (MODE_PULSES) {
                if (MODE_PULSES.size() >= 8) {
                    MODE_PULSES.remove(0);
                }
                MODE_PULSES.add(new ModePulse(px, py + 1.05, pz, isCreative, 0, 12));
            }
        }
    }

    public static void syncLocalFallback(int playerId, boolean hovering, boolean boosting) {
        PlayerJetpackState state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerJetpackState());
        if (!state.syncedFromServer) {
            boolean wasBoosting = state.boosting;
            state.hovering = hovering;
            state.boosting = boosting;
            if (!wasBoosting && boosting) {
                state.pendingBoostIgniteSound = true;
            }
        }
    }

    public static void spawnMachRing(double x, double y, double z, float dirX, float dirY, float dirZ, boolean boosted) {
        float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (len < 1.0e-4f) {
            return;
        }
        synchronized (MACH_RINGS) {
            if (MACH_RINGS.size() >= 24) {
                MACH_RINGS.remove(0);
            }
            MACH_RINGS.add(new MachRing(x, y, z, dirX / len, dirY / len, dirZ / len, boosted, 0, 14));
        }
    }

    public static List<MachRing> snapshotMachRings() {
        synchronized (MACH_RINGS) {
            if (MACH_RINGS.isEmpty()) {
                return List.of();
            }
            return new ArrayList<>(MACH_RINGS);
        }
    }

    public static List<ModePulse> snapshotModePulses() {
        synchronized (MODE_PULSES) {
            if (MODE_PULSES.isEmpty()) {
                return List.of();
            }
            return new ArrayList<>(MODE_PULSES);
        }
    }

    public static void tickWorldEffects() {
        synchronized (MACH_RINGS) {
            Iterator<MachRing> it = MACH_RINGS.iterator();
            while (it.hasNext()) {
                MachRing r = it.next();
                r.prevAgeTicks = r.ageTicks;
                r.ageTicks++;
                if (r.ageTicks > r.maxAgeTicks) {
                    it.remove();
                }
            }
        }
        synchronized (MODE_PULSES) {
            Iterator<ModePulse> it = MODE_PULSES.iterator();
            while (it.hasNext()) {
                ModePulse p = it.next();
                p.prevAgeTicks = p.ageTicks;
                p.ageTicks++;
                if (p.ageTicks > p.maxAgeTicks) {
                    it.remove();
                }
            }
        }
    }

    public record TrailPoint(double lx, double ly, double lz, double rx, double ry, double rz, float speed) {}

    public static final class MachRing {
        public final double x;
        public final double y;
        public final double z;
        public final float dirX;
        public final float dirY;
        public final float dirZ;
        public final boolean boosted;
        public int ageTicks;
        public int prevAgeTicks;
        public final int maxAgeTicks;

        public MachRing(double x, double y, double z, float dirX, float dirY, float dirZ,
                        boolean boosted, int ageTicks, int maxAgeTicks) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
            this.boosted = boosted;
            this.ageTicks = ageTicks;
            this.prevAgeTicks = ageTicks;
            this.maxAgeTicks = maxAgeTicks;
        }

        public float getProgress(float partialTick) {
            float age = prevAgeTicks + (ageTicks - prevAgeTicks) * partialTick;
            return Math.max(0.0f, Math.min(1.0f, age / (float) maxAgeTicks));
        }
    }

    public static final class ModePulse {
        public final double x;
        public final double y;
        public final double z;
        public final boolean creativeMode;
        public int ageTicks;
        public int prevAgeTicks;
        public final int maxAgeTicks;

        public ModePulse(double x, double y, double z, boolean creativeMode, int ageTicks, int maxAgeTicks) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.creativeMode = creativeMode;
            this.ageTicks = ageTicks;
            this.prevAgeTicks = ageTicks;
            this.maxAgeTicks = maxAgeTicks;
        }

        public float getProgress(float partialTick) {
            float age = prevAgeTicks + (ageTicks - prevAgeTicks) * partialTick;
            return Math.max(0.0f, Math.min(1.0f, age / (float) maxAgeTicks));
        }
    }

    public static final class PlayerJetpackState {
        public boolean hovering = false;
        public boolean boosting = false;
        public boolean syncedFromServer = false;

        public float hoverAmount = 0.0f;
        public float prevHoverAmount = 0.0f;

        public float elytraAmount = 0.0f;
        public float prevElytraAmount = 0.0f;

        public float boostAmount = 0.0f;
        public float prevBoostAmount = 0.0f;

        public float modeFlash = 0.0f;
        public float prevModeFlash = 0.0f;
        public boolean modeFlashCreative = true;

        public boolean pendingBoostIgniteSound = false;
        public byte pendingModeSound = MODE_EVENT_NONE;

        public int machRingCooldown = 0;

        // Rolling hand wind-strip history for silky 2-ribbon trails in Elytra flight
        public final Deque<TrailPoint> wingTrails = new ArrayDeque<>();
        private static final int MAX_TRAIL_POINTS = 22;

        public void tick(boolean isFallFlying) {
            prevHoverAmount = hoverAmount;
            prevElytraAmount = elytraAmount;
            prevBoostAmount = boostAmount;
            prevModeFlash = modeFlash;

            hoverAmount = approach(hoverAmount, hovering && !isFallFlying ? 1.0f : 0.0f, 0.16f);
            elytraAmount = approach(elytraAmount, isFallFlying ? 1.0f : 0.0f, 0.22f);
            boostAmount = approach(boostAmount, (isFallFlying && boosting) ? 1.0f : 0.0f, 0.20f);

            modeFlash *= 0.80f;
            if (modeFlash < 0.005f) {
                modeFlash = 0.0f;
            }

            if (machRingCooldown > 0) {
                machRingCooldown--;
            }

            if (!isFallFlying) {
                synchronized (wingTrails) {
                    if (!wingTrails.isEmpty()) {
                        wingTrails.pollFirst();
                        if (!wingTrails.isEmpty()) {
                            wingTrails.pollFirst();
                        }
                    }
                }
            }
        }

        public void recordWingTrail(double lx, double ly, double lz, double rx, double ry, double rz, float speed) {
            synchronized (wingTrails) {
                while (wingTrails.size() >= MAX_TRAIL_POINTS) {
                    wingTrails.pollFirst();
                }
                wingTrails.addLast(new TrailPoint(lx, ly, lz, rx, ry, rz, speed));
            }
        }

        public List<TrailPoint> snapshotWingTrails() {
            synchronized (wingTrails) {
                if (wingTrails.size() < 2) {
                    return List.of();
                }
                return new ArrayList<>(wingTrails);
            }
        }

        public float getHoverAmount(float partialTick) {
            return prevHoverAmount + (hoverAmount - prevHoverAmount) * partialTick;
        }

        public float getElytraAmount(float partialTick) {
            return prevElytraAmount + (elytraAmount - prevElytraAmount) * partialTick;
        }

        public float getBoostAmount(float partialTick) {
            return prevBoostAmount + (boostAmount - prevBoostAmount) * partialTick;
        }

        public float getModeFlash(float partialTick) {
            return prevModeFlash + (modeFlash - prevModeFlash) * partialTick;
        }

        public boolean canBeEvicted() {
            synchronized (wingTrails) {
                return !hovering && !boosting
                        && hoverAmount <= 0.0f && prevHoverAmount <= 0.0f
                        && elytraAmount <= 0.0f && prevElytraAmount <= 0.0f
                        && boostAmount <= 0.0f && prevBoostAmount <= 0.0f
                        && modeFlash <= 0.0f && prevModeFlash <= 0.0f
                        && wingTrails.isEmpty();
            }
        }

        private static float approach(float current, float target, float step) {
            if (current < target) {
                return Math.min(target, current + step);
            }
            return Math.max(target, current - step);
        }
    }
}
