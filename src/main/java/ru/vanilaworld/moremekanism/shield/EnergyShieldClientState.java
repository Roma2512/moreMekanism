package ru.vanilaworld.moremekanism.shield;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class EnergyShieldClientState {

    private static final Map<Integer, PlayerShieldState> STATES = new ConcurrentHashMap<>();

    private EnergyShieldClientState() {
    }

    public static void clear() {
        STATES.clear();
    }

    @Nullable
    public static PlayerShieldState get(int entityId) {
        return STATES.get(entityId);
    }

    public static Map<Integer, PlayerShieldState> allStates() {
        return STATES;
    }

    public static void onStateSync(int entityId, @Nullable EnergyShieldTier tier, float energyRatio, boolean playTransitionFx) {
        PlayerShieldState state = STATES.computeIfAbsent(entityId, id -> new PlayerShieldState());
        EnergyShieldTier previous = state.activeTier;
        state.activeTier = tier;
        state.energyRatio = energyRatio;
        if (tier != null) {
            state.renderTier = tier;
        }
        state.syncedFromServer = true;

        if (playTransitionFx) {
            if (previous == null && tier != null) {
                state.pendingActivateFx = true;
                if (tier.getDisplayMode() == EnergyShieldTier.DisplayMode.FULL_ON_HIT) {
                    // Brief diagnostic flash so the player visually confirms Advanced shield armed
                    state.hitVisibility = Math.max(state.hitVisibility, 0.72f);
                    state.hitHoldTicks = Math.max(state.hitHoldTicks, 3);
                }
            } else if (previous != null && tier == null) {
                state.pendingDeactivateFx = true;
            } else if (previous != null && tier != null && previous != tier) {
                state.pendingActivateFx = true;
                if (tier.getDisplayMode() == EnergyShieldTier.DisplayMode.FULL_ON_HIT) {
                    state.hitVisibility = Math.max(state.hitVisibility, 0.72f);
                    state.hitHoldTicks = Math.max(state.hitHoldTicks, 3);
                }
            }
        }
    }

    public static void syncLocalFallback(int entityId, @Nullable EnergyShieldTier.ActiveShieldInfo info) {
        PlayerShieldState state = STATES.get(entityId);
        if (info == null) {
            if (state != null && !state.syncedFromServer) {
                state.activeTier = null;
            }
            return;
        }
        if (state == null) {
            state = STATES.computeIfAbsent(entityId, id -> new PlayerShieldState());
            state.activeTier = info.tier();
            state.renderTier = info.tier();
            state.energyRatio = info.energyRatio();
            if (info.tier().getDisplayMode() == EnergyShieldTier.DisplayMode.ALWAYS_ON) {
                state.deployProgress = 1.0f;
                state.prevDeployProgress = 1.0f;
            }
        } else if (!state.syncedFromServer) {
            state.activeTier = info.tier();
            state.renderTier = info.tier();
            state.energyRatio = info.energyRatio();
        } else if (state.activeTier == info.tier()) {
            state.energyRatio = info.energyRatio();
        }
    }

    public static void onImpact(int entityId, EnergyShieldTier tier, float dirX, float dirY, float dirZ, float intensity) {
        PlayerShieldState state = STATES.computeIfAbsent(entityId, id -> new PlayerShieldState());
        state.renderTier = tier;

        float len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        if (len < 1.0e-4f) {
            dirX = 0.0f;
            dirY = 0.25f;
            dirZ = 1.0f;
            len = (float) Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
        }
        float nx = dirX / len;
        float ny = dirY / len;
        float nz = dirZ / len;
        float clampedIntensity = Math.max(0.35f, Math.min(2.0f, intensity));

        int rippleTicks = (tier.getDisplayMode() == EnergyShieldTier.DisplayMode.LOCALIZED_ON_HIT) ? 24 : 18;
        synchronized (state.ripples) {
            if (state.ripples.size() >= 6) {
                state.ripples.remove(0);
            }
            state.ripples.add(new ImpactRipple(tier, nx, ny, nz, 0, rippleTicks, clampedIntensity));
        }

        if (tier.getDisplayMode() == EnergyShieldTier.DisplayMode.FULL_ON_HIT) {
            state.hitVisibility = 1.0f;
            state.prevHitVisibility = Math.max(state.prevHitVisibility, 0.35f);
            state.hitHoldTicks = 12;
        }

        state.impactRecoil = Math.min(1.0f, state.impactRecoil + 0.65f * clampedIntensity);
        state.hudImpactFlash = Math.min(1.0f, Math.max(state.hudImpactFlash, 0.80f * clampedIntensity));
        state.hudImpactDirX = nx;
        state.hudImpactDirZ = nz;

        synchronized (state.pendingImpacts) {
            state.pendingImpacts.add(new PendingImpactFx(tier, nx, ny, nz, clampedIntensity));
        }
    }

    public static void remove(int entityId) {
        STATES.remove(entityId);
    }

    public static final class ImpactRipple {
        public final EnergyShieldTier tier;
        public final float dirX;
        public final float dirY;
        public final float dirZ;
        public int ageTicks;
        public int prevAgeTicks;
        public final int maxAgeTicks;
        public final float intensity;

        public ImpactRipple(EnergyShieldTier tier, float dirX, float dirY, float dirZ,
                            int ageTicks, int maxAgeTicks, float intensity) {
            this.tier = tier;
            this.dirX = dirX;
            this.dirY = dirY;
            this.dirZ = dirZ;
            this.ageTicks = ageTicks;
            this.prevAgeTicks = ageTicks;
            this.maxAgeTicks = maxAgeTicks;
            this.intensity = intensity;
        }

        public float getProgress(float partialTick) {
            float age = prevAgeTicks + (ageTicks - prevAgeTicks) * partialTick;
            return Math.max(0.0f, Math.min(1.0f, age / (float) maxAgeTicks));
        }
    }

    public record PendingImpactFx(EnergyShieldTier tier, float dirX, float dirY, float dirZ, float intensity) {}

    public static final class PlayerShieldState {
        @Nullable
        public EnergyShieldTier activeTier;
        @Nullable
        public EnergyShieldTier renderTier;
        public float energyRatio = 1.0f;
        public boolean syncedFromServer = false;

        public float deployProgress = 0.0f;
        public float prevDeployProgress = 0.0f;

        // Reactive full-dome visibility for FULL_ON_HIT tier (Advanced)
        public float hitVisibility = 0.0f;
        public float prevHitVisibility = 0.0f;
        public int hitHoldTicks = 0;

        public float impactRecoil = 0.0f;
        public float prevImpactRecoil = 0.0f;

        public float hudImpactFlash = 0.0f;
        public float prevHudImpactFlash = 0.0f;
        public float hudImpactDirX = 0.0f;
        public float hudImpactDirZ = 1.0f;

        public boolean pendingActivateFx = false;
        public boolean pendingDeactivateFx = false;

        public final List<ImpactRipple> ripples = new ArrayList<>();
        public final List<PendingImpactFx> pendingImpacts = new ArrayList<>();

        public void tick() {
            prevDeployProgress = deployProgress;
            prevHitVisibility = hitVisibility;
            prevImpactRecoil = impactRecoil;
            prevHudImpactFlash = hudImpactFlash;

            if (activeTier != null && activeTier.getDisplayMode() == EnergyShieldTier.DisplayMode.ALWAYS_ON) {
                deployProgress = Math.min(1.0f, deployProgress + 0.14f);
            } else {
                deployProgress = Math.max(0.0f, deployProgress - 0.16f);
            }

            if (hitHoldTicks > 0) {
                hitHoldTicks--;
            } else if (hitVisibility > 0.0f) {
                hitVisibility = Math.max(0.0f, hitVisibility - 0.068f);
            }

            impactRecoil *= 0.72f;
            if (impactRecoil < 0.005f) {
                impactRecoil = 0.0f;
            }

            hudImpactFlash *= 0.82f;
            if (hudImpactFlash < 0.005f) {
                hudImpactFlash = 0.0f;
            }

            synchronized (ripples) {
                Iterator<ImpactRipple> it = ripples.iterator();
                while (it.hasNext()) {
                    ImpactRipple r = it.next();
                    r.prevAgeTicks = r.ageTicks;
                    r.ageTicks++;
                    if (r.ageTicks > r.maxAgeTicks) {
                        it.remove();
                    }
                }
            }

            if (activeTier == null && deployProgress <= 0.0f && hitVisibility <= 0.0f
                    && ripples.isEmpty() && hudImpactFlash <= 0.0f) {
                renderTier = null;
            }
        }

        public float getDeployProgress(float partialTick) {
            return prevDeployProgress + (deployProgress - prevDeployProgress) * partialTick;
        }

        public float getHitVisibility(float partialTick) {
            return prevHitVisibility + (hitVisibility - prevHitVisibility) * partialTick;
        }

        public float getImpactRecoil(float partialTick) {
            return prevImpactRecoil + (impactRecoil - prevImpactRecoil) * partialTick;
        }

        public float getHudImpactFlash(float partialTick) {
            return prevHudImpactFlash + (hudImpactFlash - prevHudImpactFlash) * partialTick;
        }

        public boolean isVisible() {
            if (renderTier == null) {
                return false;
            }
            return switch (renderTier.getDisplayMode()) {
                case ALWAYS_ON -> deployProgress > 0.001f || prevDeployProgress > 0.001f;
                case FULL_ON_HIT -> hitVisibility > 0.001f || prevHitVisibility > 0.001f;
                case LOCALIZED_ON_HIT -> !ripples.isEmpty();
            };
        }

        public boolean isHudVisible() {
            if (renderTier == null) {
                return false;
            }
            if (renderTier.getDisplayMode() == EnergyShieldTier.DisplayMode.ALWAYS_ON) {
                return deployProgress > 0.001f || prevDeployProgress > 0.001f;
            }
            return hudImpactFlash > 0.005f || prevHudImpactFlash > 0.005f;
        }

        public boolean canBeEvicted() {
            return activeTier == null
                    && deployProgress <= 0.0f && prevDeployProgress <= 0.0f
                    && hitVisibility <= 0.0f && prevHitVisibility <= 0.0f
                    && ripples.isEmpty()
                    && hudImpactFlash <= 0.0f && prevHudImpactFlash <= 0.0f;
        }
    }
}
