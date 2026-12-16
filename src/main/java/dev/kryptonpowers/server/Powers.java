package dev.kryptonpowers.server;

import dev.kryptonpowers.Ability;
import dev.kryptonpowers.ModAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.*;

/** All server-side ability logic. State is kept per player UUID and cleared on logout / death. */
public final class Powers {
    private Powers() {}

    private static final float[] SPEEDS = {0.05f, 0.1f, 0.2f, 0.35f, 0.5f, 0.7f};
    private static final int DEFAULT_LEVEL = 2;
    private static final int SONIC_LEVEL = 4; // index into SPEEDS from which blocks get broken

    private static final Map<UUID, EnumSet<Ability>> HELD = new HashMap<>();
    private static final Map<UUID, Long> PUNCH_START = new HashMap<>();
    private static final Map<UUID, UUID> GRABBED = new HashMap<>();
    private static final Map<UUID, Integer> FLIGHT_LEVEL = new HashMap<>();
    private static final Set<UUID> FLYING = new HashSet<>();
    private static final Set<UUID> SONIC = new HashSet<>();
    private static final Map<UUID, Vec3> LAST_POS = new HashMap<>();
    private static final Map<UUID, Long> DIVING = new HashMap<>();
    private static final Map<UUID, long[]> COOLDOWNS = new HashMap<>();
    private static final List<Thrown> THROWN = new ArrayList<>();

    private static final class Thrown {
        final Entity entity;
        final UUID thrower;
        final long start;
        double lastSpeed;
        Thrown(Entity entity, UUID thrower, long start) {
            this.entity = entity; this.thrower = thrower; this.start = start;
        }
    }

    // ------------------------------------------------------------------ input

    public static void handle(ServerPlayer p, Ability a, boolean pressed) {
        if (!p.isAlive() || p.isSpectator()) return;
        if (!p.getData(ModAttachments.KRYPTONIAN)) {
            if (pressed) p.displayClientMessage(Component.translatable("msg.kryptonpowers.no_powers"), true);
            return;
        }
        UUID id = p.getUUID();
        switch (a) {
            case HEAT_VISION, FROST_BREATH -> {
                if (pressed) {
                    HELD.computeIfAbsent(id, k -> EnumSet.noneOf(Ability.class)).add(a);
                } else {
                    EnumSet<Ability> s = HELD.get(id);
                    if (s != null) s.remove(a);
                }
            }
            case THUNDERCLAP -> { if (pressed) thunderclap(p); }
            case PUNCH -> {
                if (pressed) {
                    PUNCH_START.put(id, p.level().getGameTime());
                } else {
                    Long start = PUNCH_START.remove(id);
                    if (start != null) punch(p, p.level().getGameTime() - start);
                }
            }
            case GRAB -> { if (pressed) toggleGrab(p); }
            case FLIGHT -> { if (pressed) toggleFlight(p); }
            case SPEED_UP -> { if (pressed) adjustSpeed(p, 1); }
            case SPEED_DOWN -> { if (pressed) adjustSpeed(p, -1); }
            case SOLAR_PULSE -> { if (pressed) solarPulse(p); }
            case DIVE -> { if (pressed) startDive(p); }
        }
    }

    public static void clear(UUID id) {
        HELD.remove(id); PUNCH_START.remove(id); GRABBED.remove(id); FLIGHT_LEVEL.remove(id);
        FLYING.remove(id); SONIC.remove(id); LAST_POS.remove(id); DIVING.remove(id); COOLDOWNS.remove(id);
    }

    // ------------------------------------------------------------------- tick

    public static void tick(ServerPlayer p) {
        if (!p.isAlive() || p.isSpectator() || !p.getData(ModAttachments.KRYPTONIAN)) return;
        EnumSet<Ability> held = HELD.get(p.getUUID());
        if (held != null) {
            if (held.contains(Ability.HEAT_VISION)) heatVision(p);
            if (held.contains(Ability.FROST_BREATH)) frostBreath(p);
        }
        tickGrab(p);
        tickFlight(p);
        tickDive(p);
    }

    // ---------------------------------------------------------------- helpers

    private static boolean ready(ServerPlayer p, Ability a, int cooldownTicks) {
        long now = p.level().getGameTime();
        long[] cd = COOLDOWNS.computeIfAbsent(p.getUUID(), k -> new long[Ability.values().length]);
        if (now < cd[a.ordinal()]) {
            double secs = (cd[a.ordinal()] - now) / 20.0;
            p.displayClientMessage(Component.translatable("msg.kryptonpowers.cooldown", String.format("%.1f", secs)), true);
            return false;
        }
        cd[a.ordinal()] = now + cooldownTicks;
        return true;
    }

    /** Ray trace along the view direction, returning an entity hit if one is closer than the first block. */
    private static HitResult rayTrace(ServerPlayer p, double range) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 end = eye.add(look.scale(range));
        BlockHitResult block = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double maxDist = block.getType() == HitResult.Type.MISS ? range : block.getLocation().distanceTo(eye);
        Vec3 end2 = eye.add(look.scale(maxDist));
        AABB box = p.getBoundingBox().expandTowards(look.scale(maxDist)).inflate(1.0);
        EntityHitResult entity = ProjectileUtil.getEntityHitResult(p.level(), p, eye, end2, box,
                e -> !e.isSpectator() && e.isPickable() && e != p);
        return entity != null ? entity : block;
    }

    private static void push(Entity e, double x, double y, double z) {
        e.setDeltaMovement(e.getDeltaMovement().add(x, y, z));
        e.hurtMarked = true;
    }

    private static boolean breakable(ServerLevel level, ServerPlayer p, BlockPos pos, float maxHardness) {
        BlockState s = level.getBlockState(pos);
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        float h = s.getDestroySpeed(level, pos);
        if (h < 0 || h >= maxHardness) return false;
        if (level.getBlockEntity(pos) != null) return false; // never delete chests, furnaces, ...
        return level.mayInteract(p, pos);
    }

    private static void crater(ServerLevel level, ServerPlayer p, BlockPos center, double r, int maxDy) {
        int ri = (int) Math.ceil(r);
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dy = -ri; dy <= Math.min(ri, maxDy); dy++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r * r) continue;
                    BlockPos bp = center.offset(dx, dy, dz);
                    if (breakable(level, p, bp, 40f)) {
                        level.setBlock(bp, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ heat vision

    private static void heatVision(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        HitResult hit = rayTrace(p, 48);
        Vec3 end = hit.getLocation();
        double len = end.distanceTo(eye);
        Vec3 dir = end.subtract(eye).normalize();
        DustParticleOptions dust = new DustParticleOptions(new Vector3f(1f, 0.15f, 0.1f), 1.2f);
        for (double d = 1.0; d < len; d += 0.75) {
            Vec3 pt = eye.add(dir.scale(d));
            level.sendParticles(dust, pt.x, pt.y - 0.1, pt.z, 1, 0, 0, 0, 0);
        }
        if (hit instanceof EntityHitResult eh) {
            Entity t = eh.getEntity();
            t.igniteForSeconds(6);
            t.hurt(level.damageSources().playerAttack(p), 2.0f);
            level.sendParticles(ParticleTypes.FLAME, end.x, end.y, end.z, 3, 0.2, 0.2, 0.2, 0.01);
        } else if (hit instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
            level.sendParticles(ParticleTypes.FLAME, end.x, end.y, end.z, 3, 0.1, 0.1, 0.1, 0.01);
            if (p.tickCount % 10 == 0) {
                BlockPos firePos = bh.getBlockPos().relative(bh.getDirection());
                if (level.getBlockState(firePos).isAir() && level.mayInteract(p, firePos)) {
                    BlockState fire = BaseFireBlock.getState(level, firePos);
                    if (fire.canSurvive(level, firePos)) level.setBlockAndUpdate(firePos, fire);
                }
            }
        }
    }

    // ----------------------------------------------------------- frost breath

    private static void frostBreath(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        double range = 10;
        for (int i = 0; i < 6; i++) {
            double d = 1 + level.random.nextDouble() * range;
            Vec3 pt = eye.add(look.scale(d));
            double spread = 0.05 * d;
            level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y - 0.2, pt.z, 1, spread, spread, spread, 0.02);
        }
        AABB box = new AABB(eye, eye.add(look.scale(range))).inflate(range * 0.35);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, x -> x != p && x.isAlive())) {
            Vec3 to = e.getBoundingBox().getCenter().subtract(eye);
            double dist = to.length();
            if (dist > range || dist < 0.01) continue;
            if (to.normalize().dot(look) < 0.9) continue;
            e.setTicksFrozen(Math.min(e.getTicksRequiredToFreeze() + 40, e.getTicksFrozen() + 8));
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 3));
            if (p.tickCount % 10 == 0) e.hurt(level.damageSources().freeze(), 2.0f);
        }
        if (p.tickCount % 5 == 0) {
            for (int d = 1; d <= 8; d++) {
                BlockPos bp = BlockPos.containing(eye.add(look.scale(d)));
                for (BlockPos q : new BlockPos[]{bp, bp.below()}) {
                    if (level.getBlockState(q).is(Blocks.WATER) && level.getFluidState(q).isSource() && level.mayInteract(p, q)) {
                        level.setBlockAndUpdate(q, Blocks.FROSTED_ICE.defaultBlockState());
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ thunderclap

    private static void thunderclap(ServerPlayer p) {
        if (!ready(p, Ability.THUNDERCLAP, 60)) return;
        ServerLevel level = p.serverLevel();
        Vec3 c = p.position();
        double r = 12;
        level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 4f, 1.2f);
        level.sendParticles(ParticleTypes.SONIC_BOOM, c.x, c.y + 1, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 1, c.z, 1, 0, 0, 0, 0);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r), x -> x != p && x.isAlive())) {
            Vec3 away = e.position().subtract(c);
            double dist = away.length();
            if (dist > r) continue;
            double f = 1 - dist / r;
            away = dist < 0.01 ? Vec3.ZERO : away.normalize();
            e.hurt(level.damageSources().playerAttack(p), (float) (4 + 10 * f));
            push(e, away.x * (1.0 + 2.0 * f), 0.4 + 0.5 * f, away.z * (1.0 + 2.0 * f));
        }
        BlockPos origin = p.blockPosition();
        for (BlockPos bp : BlockPos.betweenClosed(origin.offset(-6, -6, -6), origin.offset(6, 6, 6))) {
            if (bp.distSqr(origin) > 36) continue;
            if (level.getBlockState(bp).is(BlockTags.IMPERMEABLE) && level.mayInteract(p, bp)) {
                level.destroyBlock(bp.immutable(), false);
            }
        }
    }

    // ------------------------------------------------------------ super punch

    private static void punch(ServerPlayer p, long chargeTicks) {
        if (!ready(p, Ability.PUNCH, 15)) return;
        double power = Mth.clamp(chargeTicks / 40.0, 0.0, 1.0);
        ServerLevel level = p.serverLevel();
        p.swing(InteractionHand.MAIN_HAND, true);
        HitResult hit = rayTrace(p, 5 + 3 * power);
        if (hit.getType() == HitResult.Type.MISS) return;
        Vec3 look = p.getLookAngle();
        Vec3 loc = hit.getLocation();
        level.playSound(null, loc.x, loc.y, loc.z, SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.5f, 0.8f);
        if (power > 0.3) {
            level.playSound(null, loc.x, loc.y, loc.z, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, (float) (1 + 2 * power), 0.9f);
            level.sendParticles(ParticleTypes.EXPLOSION, loc.x, loc.y, loc.z, 1, 0, 0, 0, 0);
        }
        if (hit instanceof EntityHitResult eh) {
            Entity t = eh.getEntity();
            t.hurt(level.damageSources().playerAttack(p), (float) (6 + 44 * power));
            push(t, look.x * (1.5 + 5 * power), 0.3 + 0.6 * power, look.z * (1.5 + 5 * power));
        } else if (power >= 0.5) {
            BlockPos center = BlockPos.containing(loc.add(look.scale(0.1)));
            crater(level, p, center, 1.5 + 2.5 * power, 4);
        }
    }

    // ---------------------------------------------------------- grab & throw

    private static LivingEntity grabbed(ServerPlayer p) {
        UUID eid = GRABBED.get(p.getUUID());
        if (eid == null) return null;
        Entity e = p.serverLevel().getEntity(eid);
        return e instanceof LivingEntity le && le.isAlive() ? le : null;
    }

    private static void toggleGrab(ServerPlayer p) {
        UUID id = p.getUUID();
        if (GRABBED.containsKey(id)) {
            throwGrabbed(p);
            return;
        }
        HitResult hit = rayTrace(p, 6);
        if (hit instanceof EntityHitResult eh && eh.getEntity() instanceof LivingEntity le) {
            GRABBED.put(id, le.getUUID());
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1f, 0.7f);
        }
    }

    private static void tickGrab(ServerPlayer p) {
        UUID id = p.getUUID();
        if (!GRABBED.containsKey(id)) return;
        LivingEntity e = grabbed(p);
        if (e == null || e.distanceTo(p) > 16) {
            GRABBED.remove(id);
            return;
        }
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 end = eye.add(look.scale(2.5));
        BlockHitResult clip = p.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (clip.getType() != HitResult.Type.MISS) {
            end = clip.getLocation().subtract(look.scale(0.5));
        }
        Vec3 target = end.subtract(0, e.getBbHeight() / 2.0, 0);
        e.fallDistance = 0;
        e.setDeltaMovement(Vec3.ZERO);
        if (e instanceof ServerPlayer sp) {
            sp.connection.teleport(target.x, target.y, target.z, sp.getYRot(), sp.getXRot());
        } else {
            e.moveTo(target.x, target.y, target.z);
            if (e instanceof Mob m) m.getNavigation().stop();
        }
    }

    private static void throwGrabbed(ServerPlayer p) {
        LivingEntity e = grabbed(p);
        GRABBED.remove(p.getUUID());
        if (e == null) return;
        e.setDeltaMovement(p.getLookAngle().scale(3.2).add(0, 0.15, 0));
        e.hurtMarked = true;
        THROWN.add(new Thrown(e, p.getUUID(), e.level().getGameTime()));
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.5f, 0.6f);
    }

    /** Called once per server tick: applies impact damage to thrown entities. */
    public static void tickThrown() {
        Iterator<Thrown> it = THROWN.iterator();
        while (it.hasNext()) {
            Thrown t = it.next();
            Entity e = t.entity;
            if (e.isRemoved() || !e.isAlive()) { it.remove(); continue; }
            long age = e.level().getGameTime() - t.start;
            boolean hit = age >= 3 && (e.horizontalCollision || e.verticalCollision || e.onGround());
            if (hit || age > 100) {
                it.remove();
                if (hit && t.lastSpeed > 1.0 && e.level() instanceof ServerLevel sl) {
                    ServerPlayer thrower = sl.getServer().getPlayerList().getPlayer(t.thrower);
                    float dmg = (float) Math.min(40.0, t.lastSpeed * 8.0);
                    e.hurt(thrower != null ? sl.damageSources().playerAttack(thrower) : sl.damageSources().generic(), dmg);
                    sl.sendParticles(ParticleTypes.EXPLOSION, e.getX(), e.getY() + 1, e.getZ(), 1, 0, 0, 0, 0);
                    sl.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 1.5f, 1f);
                }
                continue;
            }
            t.lastSpeed = e.getDeltaMovement().length();
        }
    }

    // ----------------------------------------------------------------- flight

    private static void applyFlight(ServerPlayer p) {
        UUID id = p.getUUID();
        Abilities ab = p.getAbilities();
        float speed = SPEEDS[FLIGHT_LEVEL.getOrDefault(id, DEFAULT_LEVEL)];
        boolean changed = false;
        if (!ab.mayfly) { ab.mayfly = true; changed = true; }
        if (ab.getFlyingSpeed() != speed) { ab.setFlyingSpeed(speed); changed = true; }
        if (changed) p.onUpdateAbilities();
    }

    private static void toggleFlight(ServerPlayer p) {
        UUID id = p.getUUID();
        Abilities ab = p.getAbilities();
        if (FLYING.remove(id)) {
            SONIC.remove(id);
            if (!p.isCreative() && !p.isSpectator()) { ab.mayfly = false; ab.flying = false; }
            ab.setFlyingSpeed(0.05f);
            p.onUpdateAbilities();
            p.displayClientMessage(Component.translatable("msg.kryptonpowers.flight_off"), true);
        } else {
            FLYING.add(id);
            FLIGHT_LEVEL.putIfAbsent(id, DEFAULT_LEVEL);
            applyFlight(p);
            ab.flying = true;
            p.onUpdateAbilities();
            p.displayClientMessage(Component.translatable("msg.kryptonpowers.flight_on"), true);
        }
    }

    private static void adjustSpeed(ServerPlayer p, int delta) {
        UUID id = p.getUUID();
        int cur = FLIGHT_LEVEL.getOrDefault(id, DEFAULT_LEVEL);
        int next = Mth.clamp(cur + delta, 0, SPEEDS.length - 1);
        FLIGHT_LEVEL.put(id, next);
        String key = next >= SONIC_LEVEL ? "msg.kryptonpowers.speed_sonic" : "msg.kryptonpowers.speed";
        p.displayClientMessage(Component.translatable(key, next + 1, SPEEDS.length), true);
        if (FLYING.contains(id)) applyFlight(p);
    }

    private static void tickFlight(ServerPlayer p) {
        UUID id = p.getUUID();
        if (!FLYING.contains(id) || DIVING.containsKey(id)) return;
        applyFlight(p);
        int lvl = FLIGHT_LEVEL.getOrDefault(id, DEFAULT_LEVEL);
        Vec3 pos = p.position();
        Vec3 last = LAST_POS.put(id, pos);
        boolean moving = last != null && last.distanceToSqr(pos) > 2.25; // faster than 1.5 blocks/tick
        if (lvl >= SONIC_LEVEL && p.getAbilities().flying && moving) {
            if (SONIC.add(id)) {
                p.serverLevel().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 2f, 1.3f);
                p.serverLevel().sendParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1, p.getZ(), 1, 0, 0, 0, 0);
            }
            sonicBreak(p);
        } else if (!moving) {
            SONIC.remove(id);
        }
    }

    private static void sonicBreak(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Vec3 look = p.getLookAngle();
        Vec3 eye = p.getEyePosition();
        for (int step = 1; step <= 3; step++) {
            BlockPos cp = BlockPos.containing(eye.add(look.scale(step * 1.5)));
            for (BlockPos bp : BlockPos.betweenClosed(cp.offset(-1, -1, -1), cp.offset(1, 1, 1))) {
                BlockPos ip = bp.immutable();
                if (breakable(level, p, ip, 40f)) level.setBlock(ip, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        Vec3 f = eye.add(look.scale(2));
        level.sendParticles(ParticleTypes.CLOUD, f.x, f.y, f.z, 4, 0.5, 0.5, 0.5, 0.05);
    }

    // -------------------------------------------------------------- ultimates

    private static void solarPulse(ServerPlayer p) {
        if (!ready(p, Ability.SOLAR_PULSE, 600)) return;
        ServerLevel level = p.serverLevel();
        Vec3 c = p.position();
        double r = 24;
        level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 4f, 0.6f);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 4f, 0.7f);
        level.sendParticles(ParticleTypes.FLASH, c.x, c.y + 1.5, c.z, 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 1, c.z, 3, 3, 1, 3, 0);
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI * 2 / 72;
            level.sendParticles(ParticleTypes.FLAME, c.x + Math.cos(a) * 6, c.y + 1, c.z + Math.sin(a) * 6, 1, 0, 0.1, 0, 0.4);
        }
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(r), x -> x != p && x.isAlive())) {
            double dist = e.distanceTo(p);
            if (dist > r) continue;
            double f = 1 - 0.6 * dist / r;
            e.hurt(level.damageSources().playerAttack(p), (float) (12 + 18 * f));
            e.igniteForSeconds(10);
        }
    }

    private static void startDive(ServerPlayer p) {
        UUID id = p.getUUID();
        if (DIVING.containsKey(id)) return;
        if (p.onGround()) {
            p.displayClientMessage(Component.translatable("msg.kryptonpowers.dive_airborne"), true);
            return;
        }
        if (!ready(p, Ability.DIVE, 200)) return;
        DIVING.put(id, p.level().getGameTime());
        p.getAbilities().flying = false;
        p.onUpdateAbilities();
    }

    private static void tickDive(ServerPlayer p) {
        UUID id = p.getUUID();
        Long start = DIVING.get(id);
        if (start == null) return;
        ServerLevel level = p.serverLevel();
        long age = level.getGameTime() - start;
        p.setDeltaMovement(0, -3.0, 0);
        p.hurtMarked = true;
        p.fallDistance = 0;
        level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 2, p.getZ(), 3, 0.3, 0.3, 0.3, 0.02);
        boolean landed = age >= 3 && (p.onGround() || p.verticalCollision);
        if (landed) {
            Vec3 c = p.position();
            crater(level, p, p.blockPosition().below(), 5.0, 0);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.DRAGON_FIREBALL_EXPLODE, SoundSource.PLAYERS, 4f, 0.6f);
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, c.x, c.y + 1, c.z, 1, 0, 0, 0, 0);
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(9), x -> x != p && x.isAlive())) {
                Vec3 away = e.position().subtract(c);
                double d = away.length();
                if (d > 9) continue;
                away = d < 0.01 ? Vec3.ZERO : away.normalize();
                e.hurt(level.damageSources().playerAttack(p), (float) (18 * (1 - d / 9.0) + 4));
                push(e, away.x * 1.5, 0.6, away.z * 1.5);
            }
        }
        if (landed || age > 200) {
            DIVING.remove(id);
            if (FLYING.contains(id)) applyFlight(p);
        }
    }
}
