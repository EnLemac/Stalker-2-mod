package com.example.stalkermod.entity;

import com.example.stalkermod.StalkerMod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.target.*;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.navigation.WallClimberNavigation;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.Animation;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;

public class StalkerEntity extends Monster implements GeoEntity {
    // ── GeckoLib ──
    private String prefix() { return agile() ? "animation.stalker_t1." : "animation.stalker."; }
    private RawAnimation loop(String n) { return RawAnimation.begin().thenLoop(prefix() + n); }
    private RawAnimation once(String n) { return RawAnimation.begin().then(prefix() + n, Animation.LoopType.PLAY_ONCE); }
    private static final EntityDataAccessor<Boolean> STALKING =
            SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> EXEC =
            SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.INT);
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    /** Vrai quand il est en pleine charge (autorise le bond et la course). */
    boolean charging = false;

    /** Dernier bruit entendu (tir, sprint...) */
    private Vec3 lastNoise;
    /** Patience avant de cesser de se cacher et de charger */
    int ambushPatience = 200;
    /** Nombre de fois touché par balle : il devient plus méfiant */
    private int bulletHits = 0;

    private final int tier;

    public StalkerEntity(EntityType<? extends Monster> type, Level level, int tier) {
        super(type, level);
        this.tier = tier;
        this.xpReward = 20 * tier * tier;
        this.ambushPatience = 70 + 30 * tier;
        this.setMaxUpStep(0.6f + 0.4f * tier);   // franchit des blocs plus hauts quand il grandit
    }

    public int getTier() { return tier; }
    /** Les rangs 1 et 2 partagent le squelette, les animations et le comportement agile. */
    public boolean agile() { return tier <= 2; }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(STALKING, false);
        entityData.define(EXEC, -1);
        entityData.define(CLIMBING, false);
    }

    // ───────────── Escalade (comme une araignée), esquive latérale, chancellement ─────────────
    private static final EntityDataAccessor<Boolean> CLIMBING =
            SynchedEntityData.defineId(StalkerEntity.class, EntityDataSerializers.BOOLEAN);
    public boolean isClimbing() { return entityData.get(CLIMBING); }
    @Override public boolean onClimbable() { return agile() && isClimbing(); }
    @Override
    protected PathNavigation createNavigation(Level lvl) {
        return agile() ? new WallClimberNavigation(this, lvl) : super.createNavigation(lvl);
    }

    private int dodgeCooldown = 0;
    private int staggerCooldown = 0;
    private int staggerTicks = 0;

    /** Faut-il esquiver : projectile qui arrive, ou joueur armé qui le vise. */
    private Vec3 threatFrom() {
        for (Projectile p : level().getEntitiesOfClass(Projectile.class, getBoundingBox().inflate(7))) {
            Vec3 v = p.getDeltaMovement();
            if (v.lengthSqr() < 0.04 || p.onGround()) continue;
            Vec3 to = position().add(0, getBbHeight() / 2, 0).subtract(p.position());
            if (to.length() > 9) continue;
            if (v.normalize().dot(to.normalize()) > 0.9) return p.position();
        }
        if (getTarget() instanceof Player pl && tickCount % 4 == 0) {
            ItemStack it = pl.getMainHandItem();
            var key = BuiltInRegistries.ITEM.getKey(it.getItem());
            if (key != null && (key.getNamespace().equals("tacz") || key.getNamespace().equals("stalkergun"))) {
                Vec3 to = position().add(0, getBbHeight() / 2, 0).subtract(pl.getEyePosition());
                double d = to.length();
                if (d > 3 && d < 24 && pl.getLookAngle().dot(to.normalize()) > 0.985 && random.nextInt(5) == 0) return pl.position();
            }
        }
        return null;
    }

    private void tickDodge() {
        if (dodgeCooldown > 0) { dodgeCooldown--; return; }
        if (!onGround() || isExecuting() || pendingTicks > 0 || staggerTicks > 0 || isStalking() || getTarget() == null) return;
        Vec3 from = threatFrom();
        if (from == null) return;
        Vec3 d = position().subtract(from); d = new Vec3(d.x, 0, d.z);
        if (d.lengthSqr() < 1.0E-4) return;
        d = d.normalize();
        double sgn = random.nextBoolean() ? 1 : -1;
        Vec3 side = new Vec3(-d.z * sgn, 0, d.x * sgn);
        Vec3 imp = side.scale(0.85).add(0, 0.28, 0);
        setDeltaMovement(getDeltaMovement().add(imp));
        hasImpulse = true;
        double yaw = getYRot() * Math.PI / 180.0;
        double left = side.x * Math.cos(yaw) + side.z * Math.sin(yaw);
        triggerAnim("dodge", left > 0 ? "dodge_l" : "dodge_r");
        playSound(StalkerMod.JUMP.get(), 0.7f, 1.2f);
        dodgeCooldown = 50 + random.nextInt(40);
        getNavigation().stop();
    }

    private void startStagger(float amount, DamageSource src) {
        staggerTicks = 22;
        staggerCooldown = 60;
        pendingTicks = 0; pendingTarget = null;
        attackCooldown = Math.max(attackCooldown, 30);
        Entity e = src.getEntity();
        Vec3 away = e != null ? position().subtract(e.position()) : getLookAngle().scale(-1);
        away = new Vec3(away.x, 0, away.z);
        if (away.lengthSqr() > 1.0E-4) {
            away = away.normalize();
            setDeltaMovement(getDeltaMovement().add(away.x * 0.55, 0.12, away.z * 0.55));
            hasImpulse = true;
        }
        getNavigation().stop();
        triggerAnim("stagger", "stagger");
        playSound(StalkerMod.HISS.get(), 1.0f, 1.25f);
    }

    /** Vrai quand le Traqueur se tapit (le joueur le regarde). */
    public boolean isStalking() { return entityData.get(STALKING); }
    void setStalking(boolean v) { entityData.set(STALKING, v); }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "move", 8, this::movePredicate));
        AnimationController<StalkerEntity> atk = new AnimationController<>(this, "attack", 4, state -> PlayState.STOP);
        if (agile()) {
            atk.triggerableAnim("pounce", once("pounce")).triggerableAnim("land", once("land"))
               .triggerableAnim("claw", once("claw")).triggerableAnim("claw2", once("claw2")).triggerableAnim("bite", once("bite"))
               .triggerableAnim("tail", once("tail")).triggerableAnim("screech", once("screech"));
        } else {
            atk.triggerableAnim("attack", once("attack"));
        }
        controllers.add(atk);
        if (agile()) controllers.add(new AnimationController<>(this, "blink", 0, state -> state.setAndContinue(loop("blink"))));
        if (agile()) controllers.add(new AnimationController<>(this, "hurt", 4, state -> PlayState.STOP).triggerableAnim("hurt", once("hurt")));
        if (agile()) controllers.add(new AnimationController<>(this, "dodge", 3, state -> PlayState.STOP).triggerableAnim("dodge_l", once("dodge_l")).triggerableAnim("dodge_r", once("dodge_r")));
        if (agile()) controllers.add(new AnimationController<>(this, "stagger", 4, state -> PlayState.STOP).triggerableAnim("stagger", once("stagger")));
        if (agile()) controllers.add(new AnimationController<>(this, "exec", 8, state -> PlayState.STOP).triggerableAnim("execute", once("execute")));
    }

    private PlayState movePredicate(AnimationState<StalkerEntity> state) {
        if (agile() && isClimbing() && !onGround()) return state.setAndContinue(loop("climb"));
        if (agile() && !onGround() && !isInWater() && getDeltaMovement().y > -1.5) return state.setAndContinue(loop("air"));
        if (isStalking()) return state.setAndContinue(loop(agile() ? (state.isMoving() ? "stalk4" : "crouch") : "stalk"));
        if (state.isMoving()) return state.setAndContinue(loop(isAggressive() ? (agile() ? "run4" : "run") : "walk"));
        return state.setAndContinue(loop("idle"));
    }

    // Attaques de palier 1 : armement visible, puis le coup part au bon moment de l'animation.
    private int pendingTicks = 0;
    private String pendingAttack = "";
    private String lastAttack = "";
    private Entity pendingTarget = null;
    private boolean strikeNow = false;
    private int attackCooldown = 0;     // délai minimal entre deux attaques
    int backoff = 0;                    // recul tactique après une attaque
    int fleeTicks = 0;                  // fuite déclenchée par une rafale de dégâts
    private float recentDamage = 0f;

    /** Choisit l'attaque selon la situation : crocs de près, queue si la cible est sur le côté ou derrière, griffes sinon. */
    private String chooseAttack(Entity t) {
        Vec3 to = t.position().subtract(position()).multiply(1, 0, 1).normalize();
        Vec3 fwd = Vec3.directionFromRotation(0, yBodyRot).multiply(1, 0, 1).normalize();
        double front = fwd.dot(to);
        double d = distanceTo(t);
        String a;
        if (front < 0.3) a = "tail";
        else if (d < 1.9 && random.nextFloat() < 0.6f) a = "bite";
        else a = random.nextFloat() < 0.7f ? (random.nextBoolean() ? "claw" : "claw2") : "bite";
        if (a.equals(lastAttack) && !a.equals("tail") && random.nextFloat() < 0.6f) a = a.equals("bite") ? "claw" : "bite";
        return a;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (agile() && !strikeNow) {
            if (level().isClientSide || pendingTicks > 0 || attackCooldown > 0 || backoff > 0 || isExecuting() || staggerTicks > 0) return false;
            pendingAttack = chooseAttack(target);
            lastAttack = pendingAttack;
            pendingTarget = target;
            pendingTicks = pendingAttack.startsWith("claw") ? 15 : (pendingAttack.equals("bite") ? 18 : 20);
            attackCooldown = 70 + random.nextInt(30);
            triggerAnim("attack", pendingAttack);
            if (!pendingAttack.equals("tail")) playSound(StalkerMod.CHATTER.get(), 0.5f, 0.8f);
            return true;
        }
        boolean ok = super.doHurtTarget(target);
        if (ok && !level().isClientSide) {
            String a = agile() ? pendingAttack : "attack";
            if (!agile()) triggerAnim("attack", a);
            if (a.equals("tail")) playSound(StalkerMod.WHIP.get(), 0.8f, 0.9f + random.nextFloat() * 0.2f);
            else playSound(StalkerMod.BITE.get(), 0.8f, a.startsWith("claw") ? 1.25f : 0.95f);
        }
        return ok;
    }

    private void tickPendingAttack() {
        Entity t = pendingTarget;
        if (t == null || !t.isAlive() || !isAlive()) { pendingTicks = 0; pendingTarget = null; return; }
        getNavigation().stop();
        getLookControl().setLookAt(t, 60f, 60f);
        if (--pendingTicks > 0) return;
        double reach = getBbWidth() * 2.0f + t.getBbWidth();
        if (distanceToSqr(t) <= reach * reach * 1.8) {
            strikeNow = true;
            try { doHurtTarget(t); } finally { strikeNow = false; }
        }
        if (!pendingAttack.equals("tail") && distanceTo(t) > 1.4) {          // petit élan vers la cible
            Vec3 dir = t.position().subtract(position()).multiply(1, 0, 1).normalize();
            setDeltaMovement(dir.x * 0.3, 0.12, dir.z * 0.3);
            hasImpulse = true;
        }
        if (random.nextFloat() < 0.55f) backoff = 30 + random.nextInt(25);   // il recule pour mieux revenir
        pendingTarget = null;
    }

    @Override public boolean causeFallDamage(float dist, float mult, DamageSource src) { return false; }

    @Override public int getAmbientSoundInterval() { return 240; }
    @Override public void playAmbientSound() { playSound(StalkerMod.AMBIENT.get(), 0.5f, 0.95f + random.nextFloat() * 0.1f); }

    /** Pas de griffes qui cliquettent sur le sol. */
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(StalkerMod.STEP.get(), 0.32f, 0.85f + random.nextFloat() * 0.25f);
    }

    @Override public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }

    /** Rang 1 à 4 : plus grand, plus résistant, plus mortel. */
    public static AttributeSupplier.Builder createAttributes(int tier) {
        double[] health = {60, 100, 160, 260};
        double[] damage = {8, 12, 18, 26};
        double[] speed  = {0.37, 0.35, 0.33, 0.31};
        double[] armor  = {6, 10, 14, 20};
        int i = tier - 1;
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, health[i])
                .add(Attributes.MOVEMENT_SPEED, speed[i])
                .add(Attributes.ATTACK_DAMAGE, damage[i])
                .add(Attributes.FOLLOW_RANGE, 48.0 + 8 * i)
                .add(Attributes.ARMOR, armor[i])
                .add(Attributes.KNOCKBACK_RESISTANCE, Math.min(1.0, 0.6 + 0.15 * i));
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new RetreatGoal(this));
        if (agile()) goalSelector.addGoal(1, new BackoffGoal(this));
        goalSelector.addGoal(2, new AmbushGoal(this));
        if (agile()) goalSelector.addGoal(1, new PounceGoal(this));
        else goalSelector.addGoal(3, new LeapAtTargetGoal(this, 0.45f));
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.75, true));
        goalSelector.addGoal(4, new InvestigateNoiseGoal(this));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.6));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 16f));

        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        // Détection : la vue ET l'ouïe. Accroupi = très discret, sprint = très bruyant.
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, 4, false, false, p -> {
            double d = distanceTo(p);
            double mult = 1.2 + 0.25 * (tier - 1);   // les grands rangs entendent mieux
            double hearing = (p.isCrouching() ? 7 : (p.isSprinting() ? 34 : 16)) * mult;
            double sight = (p.isCrouching() ? 14 : 36) * mult;
            return d <= hearing || (d <= sight && hasLineOfSight(p));
        }));
    }

    /** Appelé par les tirs (TaCZ) ou tout autre bruit. */
    public void hearNoise(Vec3 pos, double loudness) {
        if (position().distanceTo(pos) <= loudness) lastNoise = pos;
    }

    Vec3 getLastNoise() { return lastNoise; }
    void clearNoise() { lastNoise = null; }

    @Override
    public void setTarget(LivingEntity t) {
        boolean spotted = t != null && getTarget() == null && !level().isClientSide;
        super.setTarget(t);
        if (t == null) ambushPatience = 70 + 30 * tier;
        if (spotted) {
            playSound(SoundEvents.RAVAGER_ROAR, 1.3f, Math.max(0.4f, 0.8f - 0.1f * tier));
            if (agile()) triggerAnim("attack", "screech");
        }
    }

    @Override
    public boolean hurt(DamageSource src, float amount) {
        if (src.is(DamageTypeTags.IS_PROJECTILE)) {
            bulletHits++;
            ambushPatience = Math.max(0, ambushPatience - 40); // moins patient après un tir
            if (src.getEntity() != null) lastNoise = src.getEntity().position();
        }
        boolean hit = super.hurt(src, amount);
        if (hit && !level().isClientSide) {
            recentDamage += amount;
            if (recentDamage > getMaxHealth() * 0.25f) { fleeTicks = 100; recentDamage = 0; pendingTicks = 0; pendingTarget = null; }
        }
        if (hit && agile() && !level().isClientSide && isAlive() && !isExecuting()) {
            boolean heavy = amount >= getMaxHealth() * 0.12f || (src.getDirectEntity() instanceof LivingEntity le && le.getMainHandItem().getItem().toString().contains("knife"));
            if (heavy && staggerCooldown <= 0 && staggerTicks <= 0) startStagger(amount, src);
            else triggerAnim("hurt", "hurt");
        }
        return hit;
    }


    // ───────────── Exécution : il attrape le joueur à la gorge puis le dévore ─────────────
    /** Durée totale de la scène (ticks) : 6 s, comme l'animation « execute ». */
    private static final int EXEC_LENGTH = 120;
    /** Tick de la morsure fatale (3,4 s). */
    private static final int EXEC_BITE = 68;
    private ServerPlayer victim;
    private boolean finishing = false;

    public boolean isExecuting() { return entityData.get(EXEC) >= 0; }
    public boolean isFinishing() { return finishing; }
    public ServerPlayer getVictim() { return victim; }

    /** Lance la scène : le joueur est tenu en l'air par la gorge. Retourne faux si impossible. */
    public boolean startExecution(ServerPlayer p) {
        if (!agile() || isExecuting() || level().isClientSide) return false;
        victim = p;
        entityData.set(EXEC, 0);
        charging = false;
        getNavigation().stop();
        p.setInvulnerable(true);
        p.startRiding(this, true);
        triggerAnim("exec", "execute");
        playSound(StalkerMod.HISS.get(), 0.8f, 0.85f);
        return true;
    }

    private void tickExecution() {
        int t = entityData.get(EXEC);
        getNavigation().stop();
        setDeltaMovement(0, Math.min(0, getDeltaMovement().y), 0);
        if (victim != null) {
            if (victim.isRemoved() || !victim.isAlive()) { endExecution(); return; }
            getLookControl().setLookAt(victim, 40f, 40f);
            if (victim.getVehicle() != this) victim.startRiding(this, true);
            if (t >= 20 && t < EXEC_BITE && t % 12 == 0)
                level().playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_HURT, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 0.7f);
            if (t == EXEC_BITE) {
                if (level() instanceof ServerLevel sl)
                    sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.defaultBlockState()),
                            victim.getX(), victim.getY() + 1.5, victim.getZ(), 50, 0.3, 0.4, 0.3, 0.12);
                playSound(StalkerMod.BITE.get(), 0.9f, 0.8f);
                ServerPlayer v = victim;
                victim = null;
                v.stopRiding();
                v.setInvulnerable(false);
                finishing = true;
                v.hurt(damageSources().mobAttack(this), Float.MAX_VALUE);
                finishing = false;
            }
        } else if (t > EXEC_BITE && t % 14 == 0) {
            playSound(StalkerMod.BITE.get(), 0.6f, 0.6f + random.nextFloat() * 0.2f);   // il mâche
        }
        if (t + 1 >= EXEC_LENGTH) { endExecution(); return; }
        entityData.set(EXEC, t + 1);
    }

    private void endExecution() {
        if (victim != null) { victim.stopRiding(); victim.setInvulnerable(false); victim = null; }
        entityData.set(EXEC, -1);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (attackCooldown > 0) attackCooldown--;
            if (backoff > 0) backoff--;
            if (fleeTicks > 0) fleeTicks--;
            if (tickCount % 40 == 0) recentDamage *= 0.5f;
            if (staggerCooldown > 0) staggerCooldown--;
            if (staggerTicks > 0) { staggerTicks--; getNavigation().stop(); }
            if (agile() && !isExecuting()) {
                boolean climb = horizontalCollision && !onGround() || (horizontalCollision && getTarget() != null && getTarget().getY() > getY() + 1.0);
                if (climb != isClimbing()) entityData.set(CLIMBING, climb);
                tickDodge();
            }
        }
        if (!level().isClientSide && pendingTicks > 0) tickPendingAttack();
        if (!level().isClientSide && isExecuting()) tickExecution();
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        if (victim != null) { victim.stopRiding(); victim.setInvulnerable(false); victim = null; }
        super.remove(reason);
    }

    @Override protected boolean canAddPassenger(Entity e) { return isExecuting(); }
    @Override public boolean isPushable() { return !isExecuting() && super.isPushable(); }

    /** Place le joueur devant la main du Traqueur : il est empoigné, soulevé, puis ramené vers la gueule. */
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction cb) {
        if (!hasPassenger(passenger)) return;
        int t = Math.max(0, entityData.get(EXEC));
        double d, h;
        if (t < 12)       { double k = t / 12.0; d = 1.9 - 0.5 * k; h = 0.0; }
        else if (t < 20)  { d = 1.4; h = 0.0; }
        else if (t < 56)  { double k = (t - 20) / 36.0; k = k * k * (3 - 2 * k); d = 1.4; h = 0.7 * k; }
        else              { double k = Math.min(1.0, (t - 56) / 12.0); d = 1.4 - 0.4 * k; h = 0.7 + 0.1 * k; }
        float yaw = yBodyRot * Mth.DEG_TO_RAD;
        double fx = -Mth.sin(yaw), fz = Mth.cos(yaw);
        double rx = -Mth.cos(yaw), rz = -Mth.sin(yaw);
        double shake = (t >= 20 && t < 56) ? Math.sin(t * 1.7) * 0.03 : 0.0;
        cb.accept(passenger, getX() + fx * d + rx * 0.3 + shake, getY() + h, getZ() + fz * d + rz * 0.3 + shake);
        passenger.setYRot(yBodyRot + 180f);
        passenger.setXRot(-8f);
    }

    public int getBulletHits() { return bulletHits; }

    @Override protected SoundEvent getAmbientSound() { return StalkerMod.AMBIENT.get(); }
    @Override protected SoundEvent getHurtSound(DamageSource s) { return StalkerMod.HURT.get(); }
    @Override protected SoundEvent getDeathSound() { return StalkerMod.DEATH.get(); }

    // ───────────── IA ─────────────

    /** Approche tactique : zigzag quand on le regarde, il se cache parfois hors de vue pour te surprendre, puis il charge. */
    static class AmbushGoal extends Goal {
        private final StalkerEntity m;
        private int state;                 // 0 = approche, 1 = cachette, 2 = charge
        private int timer, dodgeTimer, side = 1;
        private Vec3 cover;
        AmbushGoal(StalkerEntity m) { this.m = m; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        @Override public boolean canUse() {
            LivingEntity t = m.getTarget();
            return t != null && t.isAlive() && m.distanceTo(t) > 2.5;
        }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public void start() { state = 0; cover = null; }
        @Override public void stop() { m.setStalking(false); m.charging = false; m.setAggressive(false); state = 0; cover = null; }

        private Vec3 findCover(LivingEntity t) {
            for (int i = 0; i < 10; i++) {
                Vec3 p = DefaultRandomPos.getPosAway(m, 12, 4, t.position());
                if (p == null) continue;
                Vec3 to = new Vec3(p.x, p.y + 1.2, p.z);
                if (m.level().clip(new ClipContext(t.getEyePosition(), to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, t)).getType() != HitResult.Type.MISS) return p;
            }
            return null;
        }
        private void charge() { state = 2; timer = 120; }

        @Override public void tick() {
            LivingEntity t = m.getTarget();
            m.getLookControl().setLookAt(t, 40, 40);
            Vec3 view = t.getViewVector(1f).normalize();
            Vec3 toMe = m.getEyePosition().subtract(t.getEyePosition()).normalize();
            boolean watched = view.dot(toMe) > 0.7 && t.hasLineOfSight(m);
            double d = m.distanceTo(t);
            if (--dodgeTimer <= 0) { dodgeTimer = 12 + m.getRandom().nextInt(22); if (m.getRandom().nextFloat() < 0.65f) side = -side; }
            switch (state) {
                case 0 -> {                                    // APPROCHE
                    m.charging = false; m.setAggressive(false); m.setStalking(watched);
                    if (watched && m.tickCount % 45 == 0) m.playSound(StalkerMod.CHATTER.get(), 0.6f, 0.9f + m.getRandom().nextFloat() * 0.2f);
                    if (!watched && d < 9) { charge(); break; }          // dos tourné et proche : il fonce
                    if (watched && d <= 9) { charge(); break; }          // trop près : il s'engage
                    if (watched) {                                        // regardé et loin : esquive, patience, cachette
                        if (--m.ambushPatience <= 0) { charge(); break; }
                        if (m.getRandom().nextInt(120) == 0) {
                            cover = findCover(t);
                            if (cover != null) { state = 1; timer = 60 + m.getRandom().nextInt(70); break; }
                        }
                        Vec3 fwd = t.position().subtract(m.position());
                        fwd = new Vec3(fwd.x, 0, fwd.z).normalize();
                        Vec3 perp = new Vec3(-fwd.z, 0, fwd.x).scale(side * 4.0);
                        Vec3 dest = m.position().add(fwd.scale(Math.min(5.0, d - 2.0))).add(perp);
                        m.getNavigation().moveTo(dest.x, dest.y, dest.z, 1.3);
                    } else {
                        m.getNavigation().moveTo(t, 1.5);
                    }
                }
                case 1 -> {                                    // CACHETTE : file hors de vue, puis guette accroupi
                    if (cover != null && m.position().distanceToSqr(cover) > 4.0 && timer > 25) {
                        m.setAggressive(true); m.setStalking(false);
                        m.getNavigation().moveTo(cover.x, cover.y, cover.z, 1.7);
                    } else {
                        m.getNavigation().stop(); m.setAggressive(false); m.setStalking(true);
                    }
                    if (--timer <= 0 || d < 6) charge();
                }
                default -> {                                   // CHARGE
                    m.charging = true; m.setStalking(false); m.setAggressive(true);
                    m.getNavigation().moveTo(t, 1.9);
                    if (--timer <= 0) { state = 0; m.charging = false; m.ambushPatience = 90 + 30 * m.tier; }
                }
            }
        }
    }

    /** Après une attaque, il recule en rond autour de sa proie avant de revenir. */
    static class BackoffGoal extends Goal {
        private final StalkerEntity m;
        BackoffGoal(StalkerEntity m) { this.m = m; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return m.backoff > 0 && m.getTarget() != null && m.pendingTicks <= 0; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public void start() { m.charging = false; m.setStalking(false); m.setAggressive(true); }
        @Override public void stop() { m.setAggressive(false); }
        @Override public void tick() {
            LivingEntity t = m.getTarget();
            m.getLookControl().setLookAt(t, 40, 40);
            if (m.getNavigation().isDone() || m.tickCount % 15 == 0) {
                Vec3 p = DefaultRandomPos.getPosAway(m, 6, 3, t.position());
                if (p != null) m.getNavigation().moveTo(p.x, p.y, p.z, 1.35);
            }
        }
    }

    /** Gravement blessé : il fuit pour se régénérer, puis revient. */
    static class RetreatGoal extends Goal {
        private final StalkerEntity m;
        RetreatGoal(StalkerEntity m) { this.m = m; setFlags(EnumSet.of(Flag.MOVE)); }
        @Override public boolean canUse() { return m.getTarget() != null && (m.fleeTicks > 0 || m.getHealth() < m.getMaxHealth() * 0.5f); }
        @Override public boolean canContinueToUse() { return m.getTarget() != null && (m.fleeTicks > 0 || m.getHealth() < m.getMaxHealth() * 0.7f); }
        @Override public void start() { m.charging = false; m.setStalking(false); m.setAggressive(true); }
        @Override public void stop() { m.setAggressive(false); }
        @Override public void tick() {
            if (m.tickCount % 20 == 0) m.heal(1.5f);
            if (m.getNavigation().isDone() && m.getTarget() != null) {
                Vec3 p = DefaultRandomPos.getPosAway(m, 16, 7, m.getTarget().position());
                if (p != null) m.getNavigation().moveTo(p.x, p.y, p.z, 1.5);
            }
        }
    }

    /** Va inspecter la source du dernier bruit entendu. */
    static class InvestigateNoiseGoal extends Goal {
        private final StalkerEntity m;
        InvestigateNoiseGoal(StalkerEntity m) { this.m = m; setFlags(EnumSet.of(Flag.MOVE)); }

        @Override public boolean canUse() { return m.getTarget() == null && m.getLastNoise() != null; }
        @Override public void start() {
            Vec3 n = m.getLastNoise();
            m.getNavigation().moveTo(n.x, n.y, n.z, 1.2);
        }
        @Override public boolean canContinueToUse() { return !m.getNavigation().isDone() && m.getTarget() == null; }
        @Override public void stop() { m.clearNoise(); }
    }

    /** Hauteur atteinte (en blocs) avec une vitesse verticale initiale v. */
    static double peak(double v) { double y = 0; for (int i = 0; i < 90 && v > 0; i++) { y += v; v = (v - 0.08) * 0.98; } return y; }
    static double vyForHeight(double h) { double lo = 0.3, hi = 1.5; for (int i = 0; i < 20; i++) { double mid = (lo + hi) / 2; if (peak(mid) < h) lo = mid; else hi = mid; } return hi; }

    /** Bondit sur sa proie, à plat comme en hauteur (jusqu'à 5 blocs) : il se ramasse, siffle, puis saute. */
    static class PounceGoal extends Goal {
        private final StalkerEntity m;
        private int phase, timer, cooldown, air;
        private boolean hitDone;
        PounceGoal(StalkerEntity m) { this.m = m; setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP, Flag.LOOK)); }

        @Override public boolean canUse() {
            LivingEntity t = m.getTarget();
            if (cooldown > 0) { cooldown--; return false; }
            if (t == null || !t.isAlive() || !m.onGround()) return false;
            double dx = t.getX() - m.getX(), dz = t.getZ() - m.getZ(), dy = t.getY() - m.getY();
            double h = Math.sqrt(dx * dx + dz * dz);
            if (dy > 5.5 || !m.hasLineOfSight(t)) return false;
            boolean inRange = (h > 3.0 && h < 16) || (dy > 1.8 && h < 10);
            return inRange && (m.charging || h < 10) && m.pendingTicks <= 0 && m.getRandom().nextInt(3) == 0;
        }
        @Override public boolean canContinueToUse() { return phase < 3 && m.getTarget() != null; }
        @Override public void start() {
            phase = 0; timer = 10; air = 0; hitDone = false;
            m.getNavigation().stop();
            m.triggerAnim("attack", "pounce");
            m.playSound(StalkerMod.HISS.get(), 0.9f, 0.9f + m.getRandom().nextFloat() * 0.2f);
        }
        @Override public void tick() {
            LivingEntity t = m.getTarget();
            if (t == null) return;
            m.getLookControl().setLookAt(t, 60, 60);
            if (phase == 0 && --timer <= 0) {                                   // BOND
                double dx = t.getX() - m.getX(), dz = t.getZ() - m.getZ(), dy = t.getY() - m.getY();
                double dist = Math.sqrt(dx * dx + dz * dz);
                double h = Math.max(1.4, Math.min(5.0, dy + 1.3 + dist * 0.05));   // hauteur visée
                double vy = vyForHeight(h);
                double y = 0, v = vy; int T = 1;                                  // temps de vol jusqu'à la hauteur de la cible
                for (int i = 1; i < 90; i++) { y += v; v = (v - 0.08) * 0.98; T = i; if (v < 0 && y <= dy) break; }
                double hs = Math.min(1.6, dist * 0.09 / (1 - Math.pow(0.91, T)));
                double nx = dist > 0.01 ? dx / dist : 0, nz = dist > 0.01 ? dz / dist : 0;
                m.setDeltaMovement(nx * hs, vy, nz * hs);
                m.hasImpulse = true;
                m.playSound(StalkerMod.JUMP.get(), 0.9f, 0.9f + m.getRandom().nextFloat() * 0.2f);
                phase = 1; timer = 6;
            } else if (phase == 1) {                                             // EN L'AIR puis RÉCEPTION
                air++;
                if (!hitDone && m.distanceTo(t) < 2.2) {                        // le bond atteint sa cible
                    hitDone = true;
                    m.strikeNow = true; m.pendingAttack = "bite";
                    try { m.doHurtTarget(t); } finally { m.strikeNow = false; }
                    m.attackCooldown = Math.max(m.attackCooldown, 40);
                }
                if ((--timer <= 0 && m.onGround()) || air > 110) {
                    m.triggerAnim("attack", "land");
                    m.playSound(StalkerMod.LAND.get(), 1.4f, 0.9f + m.getRandom().nextFloat() * 0.2f);
                    phase = 2; timer = 8;
                }
            } else if (phase == 2 && --timer <= 0) {
                phase = 3;
            }
        }
        @Override public void stop() { cooldown = 25 + m.getRandom().nextInt(35); phase = 0; }
    }
}
