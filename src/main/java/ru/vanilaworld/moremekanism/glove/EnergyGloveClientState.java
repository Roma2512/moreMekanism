package ru.vanilaworld.moremekanism.glove;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class EnergyGloveClientState {

    public static final byte BURST_GRAB = 0;
    public static final byte BURST_RELEASE = 1;
    public static final byte BURST_THROW = 2;
    public static final byte BURST_PUSH = 3;
    public static final byte BURST_OVERLOAD = 4;

    private static final Map<Integer, PlayerGloveState> PLAYER_STATES = new ConcurrentHashMap<>();
    private static final List<PushShockwave> PUSH_WAVES = new ArrayList<>();
    private static final List<ThrowBlast> THROW_BLASTS = new ArrayList<>();
    private static final List<PendingGloveFx> PENDING_FX = new ArrayList<>();
    private static final LocalHeldState LOCAL_HELD = new LocalHeldState();

    private EnergyGloveClientState() {
    }

    public static void clear() {
        PLAYER_STATES.clear();
        synchronized (PUSH_WAVES) {
            PUSH_WAVES.clear();
        }
        synchronized (THROW_BLASTS) {
            THROW_BLASTS.clear();
        }
        synchronized (PENDING_FX) {
            PENDING_FX.clear();
        }
        LOCAL_HELD.reset();
    }

    public static LocalHeldState getLocalHeldState() {
        return LOCAL_HELD;
    }

    public static boolean isLocallyHeld() {
        return LOCAL_HELD.active;
    }

    public static void onLocalPlayerHoldSync(boolean held, double targetX, double targetY, double targetZ,
                                             double maxSpeed, float smoothing) {
        if (!held) {
            LOCAL_HELD.active = false;
            LOCAL_HELD.ticksSincePacket = 0;
            return;
        }
        LOCAL_HELD.active = true;
        LOCAL_HELD.targetX = targetX;
        LOCAL_HELD.targetY = targetY;
        LOCAL_HELD.targetZ = targetZ;
        LOCAL_HELD.maxSpeed = maxSpeed;
        LOCAL_HELD.smoothing = smoothing;
        LOCAL_HELD.ticksSincePacket = 0;
    }

    @Nullable
    public static PlayerGloveState getPlayerState(int playerId) {
        return PLAYER_STATES.get(playerId);
    }

    public static Map<Integer, PlayerGloveState> allPlayerStates() {
        return PLAYER_STATES;
    }

    public static void onGrabSync(int playerId, int grabbedEntityId, @Nullable UUID grabbedSubLevelId, boolean mainHand, float loadRatio) {
        PlayerGloveState state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerGloveState());
        boolean targetChanged = (state.grabbedEntityId != grabbedEntityId)
                || !Objects.equals(state.grabbedSubLevelId, grabbedSubLevelId);
        if (targetChanged && (grabbedEntityId > 0 || grabbedSubLevelId != null)) {
            state.lockProgress = 0.0f;
            state.prevLockProgress = 0.0f;
        }
        state.grabbedEntityId = grabbedEntityId;
        state.grabbedSubLevelId = grabbedSubLevelId;
        state.mainHand = mainHand;
        state.loadRatio = (grabbedEntityId > 0 || grabbedSubLevelId != null)
                ? Math.max(0.0f, Math.min(1.0f, loadRatio))
                : 0.0f;
        state.syncedFromServer = true;
    }

    public static void syncLocalFallback(int playerId, int grabbedEntityId, @Nullable UUID grabbedSubLevelId, boolean mainHand) {
        PlayerGloveState state = PLAYER_STATES.get(playerId);
        if (grabbedEntityId <= 0 && grabbedSubLevelId == null) {
            if (state != null && !state.syncedFromServer) {
                state.grabbedEntityId = -1;
                state.grabbedSubLevelId = null;
                state.loadRatio = 0.0f;
            }
            return;
        }
        if (state == null) {
            state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerGloveState());
            state.grabbedEntityId = grabbedEntityId;
            state.grabbedSubLevelId = grabbedSubLevelId;
            state.mainHand = mainHand;
            state.lockProgress = 1.0f;
            state.prevLockProgress = 1.0f;
        } else if (!state.syncedFromServer) {
            state.grabbedEntityId = grabbedEntityId;
            state.grabbedSubLevelId = grabbedSubLevelId;
            state.mainHand = mainHand;
        }
    }

    public static void onLocalScrollPulse(int playerId, float direction) {
        PlayerGloveState state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerGloveState());
        state.scrollPulse = 1.0f;
        state.scrollDir = direction >= 0.0f ? 1.0f : -1.0f;
        state.pendingScrollSound = true;
    }

    public static void onBurst(int playerId, byte burstType, double x, double y, double z,
                               float dirX, float dirY, float dirZ,
                               double auxX, double auxY, double auxZ) {
        PlayerGloveState state = PLAYER_STATES.computeIfAbsent(playerId, id -> new PlayerGloveState());

        if (burstType == BURST_PUSH) {
            synchronized (PUSH_WAVES) {
                if (PUSH_WAVES.size() >= 8) {
                    PUSH_WAVES.remove(0);
                }
                PUSH_WAVES.add(new PushShockwave(x, y, z, 0, 13));
            }
            state.hudRecoilFlash = 1.0f;
            state.hudRecoilWasPush = true;
            state.hudRecoilWasOverload = false;
        } else if (burstType == BURST_THROW) {
            float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
            float nx = len > 1.0e-4f ? dirX / len : 0.0f;
            float ny = len > 1.0e-4f ? dirY / len : 0.0f;
            float nz = len > 1.0e-4f ? dirZ / len : 1.0f;
            synchronized (THROW_BLASTS) {
                if (THROW_BLASTS.size() >= 10) {
                    THROW_BLASTS.remove(0);
                }
                THROW_BLASTS.add(new ThrowBlast(x, y, z, auxX, auxY, auxZ, nx, ny, nz, 0, 11));
            }
            state.hudRecoilFlash = Math.max(state.hudRecoilFlash, 0.85f);
            state.hudRecoilWasPush = false;
            state.hudRecoilWasOverload = false;
        } else if (burstType == BURST_GRAB) {
            state.lockProgress = 0.0f;
            state.prevLockProgress = 0.0f;
        } else if (burstType == BURST_OVERLOAD) {
            state.hudRecoilFlash = Math.max(state.hudRecoilFlash, 0.55f);
            state.hudRecoilWasPush = false;
            state.hudRecoilWasOverload = true;
        }

        synchronized (PENDING_FX) {
            if (PENDING_FX.size() >= 24) {
                PENDING_FX.remove(0);
            }
            PENDING_FX.add(new PendingGloveFx(playerId, burstType, x, y, z, dirX, dirY, dirZ));
        }
    }

    public static List<PendingGloveFx> drainPendingFx() {
        synchronized (PENDING_FX) {
            if (PENDING_FX.isEmpty()) {
                return List.of();
            }
            List<PendingGloveFx> copy = new ArrayList<>(PENDING_FX);
            PENDING_FX.clear();
            return copy;
        }
    }

    public static List<PushShockwave> snapshotPushWaves() {
        synchronized (PUSH_WAVES) {
            if (PUSH_WAVES.isEmpty()) {
                return List.of();
            }
            return new ArrayList<>(PUSH_WAVES);
        }
    }

    public static List<ThrowBlast> snapshotThrowBlasts() {
        synchronized (THROW_BLASTS) {
            if (THROW_BLASTS.isEmpty()) {
                return List.of();
            }
            return new ArrayList<>(THROW_BLASTS);
        }
    }

    public static void tickWorldBursts() {
        synchronized (PUSH_WAVES) {
            Iterator<PushShockwave> it = PUSH_WAVES.iterator();
            while (it.hasNext()) {
                PushShockwave w = it.next();
                w.prevAgeTicks = w.ageTicks;
                w.ageTicks++;
                if (w.ageTicks > w.maxAgeTicks) {
                    it.remove();
                }
            }
        }
        synchronized (THROW_BLASTS) {
            Iterator<ThrowBlast> it = THROW_BLASTS.iterator();
            while (it.hasNext()) {
                ThrowBlast b = it.next();
                b.prevAgeTicks = b.ageTicks;
                b.ageTicks++;
                if (b.ageTicks > b.maxAgeTicks) {
                    it.remove();
                }
            }
        }
    }

    public record PendingGloveFx(int playerId, byte burstType, double x, double y, double z,
                                 float dirX, float dirY, float dirZ) {}

    public static final class PushShockwave {
        public final double x;
        public final double y;
        public final double z;
        public int ageTicks;
        public int prevAgeTicks;
        public final int maxAgeTicks;

        public PushShockwave(double x, double y, double z, int ageTicks, int maxAgeTicks) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.ageTicks = ageTicks;
            this.prevAgeTicks = ageTicks;
            this.maxAgeTicks = maxAgeTicks;
        }

        public float getProgress(float partialTick) {
            float age = prevAgeTicks + (ageTicks - prevAgeTicks) * partialTick;
            return Math.max(0.0f, Math.min(1.0f, age / (float) maxAgeTicks));
        }
    }

    public static final class ThrowBlast {
        public final double targetX;
        public final double targetY;
        public final double targetZ;
        public final double handX;
        public final double handY;
        public final double handZ;
        public final float dirX;
        public final float dirY;
        public final float dirZ;
        public int ageTicks;
        public int prevAgeTicks;
        public final int maxAgeTicks;

        public ThrowBlast(double targetX, double targetY, double targetZ,
                          double handX, double handY, double handZ,
                          float dirX, float dirY, float dirZ,
                          int ageTicks, int maxAgeTicks) {
            this.targetX = targetX;
            this.targetY = targetY;
            this.targetZ = targetZ;
            this.handX = handX;
            this.handY = handY;
            this.handZ = handZ;
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
            this.ageTicks = ageTicks;
            this.prevAgeTicks = ageTicks;
            this.maxAgeTicks = maxAgeTicks;
        }

        public float getProgress(float partialTick) {
            float age = prevAgeTicks + (ageTicks - prevAgeTicks) * partialTick;
            return Math.max(0.0f, Math.min(1.0f, age / (float) maxAgeTicks));
        }
    }

    public static final class PlayerGloveState {
        public int grabbedEntityId = -1;
        @Nullable
        public UUID grabbedSubLevelId = null;
        public boolean mainHand = true;
        public boolean syncedFromServer = false;
        public float loadRatio = 0.0f;

        public float lockProgress = 0.0f;
        public float prevLockProgress = 0.0f;

        public float scrollPulse = 0.0f;
        public float prevScrollPulse = 0.0f;
        public float scrollDir = 1.0f;
        public boolean pendingScrollSound = false;

        public float hudRecoilFlash = 0.0f;
        public float prevHudRecoilFlash = 0.0f;
        public boolean hudRecoilWasPush = false;
        public boolean hudRecoilWasOverload = false;

        public boolean isHoldingAnything() {
            return grabbedEntityId > 0 || grabbedSubLevelId != null;
        }

        public void tick() {
            prevLockProgress = lockProgress;
            prevScrollPulse = scrollPulse;
            prevHudRecoilFlash = hudRecoilFlash;

            if (isHoldingAnything()) {
                lockProgress = Math.min(1.0f, lockProgress + 0.22f);
            } else {
                lockProgress = Math.max(0.0f, lockProgress - 0.25f);
            }

            scrollPulse *= 0.72f;
            if (scrollPulse < 0.005f) {
                scrollPulse = 0.0f;
            }

            hudRecoilFlash *= 0.78f;
            if (hudRecoilFlash < 0.005f) {
                hudRecoilFlash = 0.0f;
            }
        }

        public float getLockProgress(float partialTick) {
            return prevLockProgress + (lockProgress - prevLockProgress) * partialTick;
        }

        public float getScrollPulse(float partialTick) {
            return prevScrollPulse + (scrollPulse - prevScrollPulse) * partialTick;
        }

        public float getHudRecoilFlash(float partialTick) {
            return prevHudRecoilFlash + (hudRecoilFlash - prevHudRecoilFlash) * partialTick;
        }

        public boolean canBeEvicted() {
            return !isHoldingAnything()
                    && lockProgress <= 0.0f && prevLockProgress <= 0.0f
                    && hudRecoilFlash <= 0.0f && prevHudRecoilFlash <= 0.0f;
        }
    }

    public static final class LocalHeldState {
        public volatile boolean active = false;
        public volatile double targetX = 0.0;
        public volatile double targetY = 0.0;
        public volatile double targetZ = 0.0;
        public volatile double maxSpeed = 1.5;
        public volatile float smoothing = 0.5f;
        public int ticksSincePacket = 0;
        public boolean appliedNoGravity = false;

        public void reset() {
            active = false;
            ticksSincePacket = 0;
            appliedNoGravity = false;
        }
    }
}
