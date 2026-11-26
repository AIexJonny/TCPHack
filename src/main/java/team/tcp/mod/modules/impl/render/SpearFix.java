// F:/TCPHack/src/main/java/team/tcp/mod/modules/impl/render/SpearFix.java
/*
 * 迁移自 Bullww 1.1.6 (dev.BULLWW.mod.modules.impl.render.SpearFix) —— 长矛修补
 * 重命名：dev.BULLWW -> team.tcp，Bullww -> tcp
 *
 * 背景：长矛（spear）是 MC「Mounts of Mayhem」更新才加入的原版物品，
 *      1.21.1 既没有这个物品、也没有它的模型/贴图/音效与持握动画。
 *      本模块把长矛的客户端表现「补」回 1.21.1：
 *        1) 自带 models/textures/sounds 资源 + ModelLoadingPlugin 动态注册模型；
 *        2) 动态注册 SoundEvent，配 assets/minecraft/sounds.json 播放攻击/命中/突刺/使用音；
 *        3) 用 mixin 重塑第一/第三人称持矛姿态、突刺动画、挥砍时长与装备动画。
 *      识别方式：物品 ID 或显示名里含 "spear"（服务端自定义物品同样适用）。
 *
 * 迁移改动点（相对原实现）：
 *  1. 全部 intermediary 名换成 Yarn 名（对照 yarn-1.21.1+build.2 映射逐条核对）。
 *  2. getTickDelta() 改用 mc.getRenderTickCounter().getTickDelta(true)。
 *  3. 模型/音效注册加静态幂等保护，避免重复注册。
 *  4. 所有设置项补中文名；补中文类注释。
 *  5. 与 TCPHack 既有 mixin 的冲突点已合并：
 *     - MixinLivingEntity.getHandSwingDuration 改为「先判定长矛、再回退 ViewModel」；
 *     - MixinItemRenderer.renderBakedItemModel 的模型替换合并进同一个 ModifyVariable。
 */

package team.tcp.mod.modules.impl.render;

import team.tcp.api.events.eventbus.EventListener;
import team.tcp.api.events.impl.ClientTickEvent;
import team.tcp.mod.modules.Module;
import team.tcp.api.utils.combat.SpearUtil;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import team.tcp.mod.modules.settings.impl.StringSetting;
import java.util.Locale;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.client.render.model.json.ModelTransformationMode;

/**
 * 长矛修补：为 1.21.1 补回原版长矛的模型、音效与持握/突刺动画。
 */
public class SpearFix extends Module {
    public static SpearFix INSTANCE;

    // ===== 设置项 =====
    public final SliderSetting strength = this.add(
        new SliderSetting("Strength", 1.0, 0.0, 1.0, 0.01).setChinese("动画强度")
    );
    public final BooleanSetting itemId = this.add(new BooleanSetting("ItemId", true).setChinese("按物品ID识别"));
    public final BooleanSetting itemName = this.add(new BooleanSetting("ItemName", true).setChinese("按物品名识别"));
    /** 自动判定：走 SpearUtil 的完整链路（ID/类名/显示名/长矛附魔/攻击距离属性）。 */
    public final BooleanSetting autoDetect = this.add(new BooleanSetting("AutoDetect", true).setChinese("自动判定长矛"));
    /** 额外的自定义关键词，逗号分隔，用于服主自定义物品名。 */
    public final StringSetting spearKeywords = this.add(
        new StringSetting("SpearKeywords", "", () -> this.autoDetect.getValue()).setChinese("自定义关键词")
    );
    public final BooleanSetting firstPerson = this.add(new BooleanSetting("FirstPerson", true).setChinese("第一人称"));
    public final BooleanSetting thirdPerson = this.add(new BooleanSetting("ThirdPerson", true).setChinese("第三人称"));
    public final BooleanSetting suppressEquip = this.add(new BooleanSetting("SuppressEquip", true).setChinese("屏蔽装备动画"));
    public final BooleanSetting useAnimation = this.add(new BooleanSetting("UseAnimation", true).setChinese("使用动画"));
    public final BooleanSetting itemTransform = this.add(new BooleanSetting("ItemTransform", true).setChinese("手持变换"));
    public final BooleanSetting swingDuration = this.add(new BooleanSetting("SwingDuration", true).setChinese("挥砍时长"));
    public final BooleanSetting grimSafe = this.add(new BooleanSetting("GrimSafe", true).setChinese("Grim兼容"));
    public final BooleanSetting allowSprint = this.add(
        new BooleanSetting("AllowSprint", false).setChinese("允许冲刺")
    );
    public final BooleanSetting viaUseFallback = this.add(new BooleanSetting("ViaUseFallback", true).setChinese("使用动画兜底"));
    public final BooleanSetting model = this.add(new BooleanSetting("Model", true).setChinese("替换模型"));
    public final BooleanSetting sounds = this.add(new BooleanSetting("Sounds", true).setChinese("音效"));
    public final BooleanSetting hitSounds = this.add(new BooleanSetting("HitSounds", true).setChinese("命中音效"));
    public final BooleanSetting useSounds = this.add(new BooleanSetting("UseSounds", true).setChinese("使用音效"));
    public final SliderSetting swingTicks = this.add(
        new SliderSetting("SwingTicks", 18, 6, 30).setChinese("挥砍tick")
    );
    public final SliderSetting chargeDelay = this.add(
        new SliderSetting("ChargeDelay", 12, 0, 30).setChinese("蓄力延迟")
    );
    public final SliderSetting forwardMovement = this.add(
        new SliderSetting("ForwardMove", 0.38, 0.0, 1.0, 0.01).setChinese("前冲位移")
    );

    // ===== 音效 ID =====
    private static final Identifier SPEAR_ATTACK_ID = Identifier.of("minecraft", "item.spear.attack");
    private static final Identifier SPEAR_HIT_ID = Identifier.of("minecraft", "item.spear.hit");
    private static final Identifier SPEAR_USE_ID = Identifier.of("minecraft", "item.spear.use");
    private static final Identifier SPEAR_LUNGE_ID = Identifier.of("minecraft", "item.spear.lunge");
    private static final Identifier SPEAR_WOOD_ATTACK_ID = Identifier.of("minecraft", "item.spear_wood.attack");
    private static final Identifier SPEAR_WOOD_HIT_ID = Identifier.of("minecraft", "item.spear_wood.hit");
    private static final Identifier SPEAR_WOOD_USE_ID = Identifier.of("minecraft", "item.spear_wood.use");

    /** 需要动态注册的 15 个长矛模型（物品栏 + 手持两套）。 */
    private static final Identifier[] SPEAR_MODELS = new Identifier[]{
        Identifier.of("minecraft", "item/wooden_spear"),
        Identifier.of("minecraft", "item/wooden_spear_in_hand"),
        Identifier.of("minecraft", "item/stone_spear"),
        Identifier.of("minecraft", "item/stone_spear_in_hand"),
        Identifier.of("minecraft", "item/copper_spear"),
        Identifier.of("minecraft", "item/copper_spear_in_hand"),
        Identifier.of("minecraft", "item/golden_spear"),
        Identifier.of("minecraft", "item/golden_spear_in_hand"),
        Identifier.of("minecraft", "item/iron_spear"),
        Identifier.of("minecraft", "item/iron_spear_in_hand"),
        Identifier.of("minecraft", "item/diamond_spear"),
        Identifier.of("minecraft", "item/diamond_spear_in_hand"),
        Identifier.of("minecraft", "item/netherite_spear"),
        Identifier.of("minecraft", "item/netherite_spear_in_hand"),
        Identifier.of("minecraft", "item/spear_in_hand")
    };

    private static SoundEvent SPEAR_ATTACK;
    private static SoundEvent SPEAR_HIT;
    private static SoundEvent SPEAR_USE;
    private static SoundEvent SPEAR_LUNGE;
    private static SoundEvent SPEAR_WOOD_ATTACK;
    private static SoundEvent SPEAR_WOOD_HIT;
    private static SoundEvent SPEAR_WOOD_USE;

    /** 注册幂等保护：模块只会构造一次，但静态方法可能被外部重复调用。 */
    private static boolean modelsRegistered;
    private static boolean soundsRegistered;

    private long lastAttackSound;
    private long lastUseSound;
    private long lastLungeSound;
    private int fallbackUseTicks;
    private int fallbackKeepAliveTicks;

    public SpearFix() {
        super("SpearFix", Module.Category.Render);
        this.setChinese("长矛修补");
        INSTANCE = this;
        registerModels();
        registerSounds();
    }

    /** 注册长矛模型：必须在 mod 初始化阶段调用，否则模型加载器已冻结。 */
    public static void registerModels() {
        if (modelsRegistered) {
            return;
        }
        modelsRegistered = true;
        try {
            ModelLoadingPlugin.register(plugin -> plugin.addModels(SPEAR_MODELS));
        } catch (Throwable ignored) {
            // 资源/API 缺失时静默降级，不影响其他功能
        }
    }

    public static void registerSounds() {
        if (soundsRegistered) {
            return;
        }
        soundsRegistered = true;
        SPEAR_ATTACK = registerSound(SPEAR_ATTACK_ID);
        SPEAR_HIT = registerSound(SPEAR_HIT_ID);
        SPEAR_USE = registerSound(SPEAR_USE_ID);
        SPEAR_LUNGE = registerSound(SPEAR_LUNGE_ID);
        SPEAR_WOOD_ATTACK = registerSound(SPEAR_WOOD_ATTACK_ID);
        SPEAR_WOOD_HIT = registerSound(SPEAR_WOOD_HIT_ID);
        SPEAR_WOOD_USE = registerSound(SPEAR_WOOD_USE_ID);
    }

    /**
     * 注册 SoundEvent。
     * 1.21.1 的 SOUND_EVENT 注册表在 bootstrap 后已冻结，运行时注册通常抛异常，
     * 此时退回未注册的 SoundEvent.of(id) —— 客户端仍会按 ID 去 sounds.json 找音频，行为一致。
     */
    private static SoundEvent registerSound(Identifier id) {
        try {
            return Registry.register(Registries.SOUND_EVENT, id, SoundEvent.of(id));
        } catch (RuntimeException e) {
            SoundEvent existing = Registries.SOUND_EVENT.get(id);
            return existing == null ? SoundEvent.of(id) : existing;
        }
    }

    // =====================================================================
    // 识别
    // =====================================================================

    /** 物品 ID 或显示名里含 "spear" 即视为长矛。 */
    public boolean shouldAnimate(ItemStack stack) {
        if (stack == null || stack.isEmpty() || this.isOff()) {
            return false;
        }
        // 1) 完整长矛判定：服务端把长矛做成「下界合金剑 + 长矛附魔/攻击距离属性」时也能命中，
        //    这是业主反馈「客户端看到的还是合金剑」的根因修法。
        if (this.autoDetect.getValue() && SpearUtil.isSpear(stack, this.spearKeywords.getValue())) {
            return true;
        }
        if (this.itemId.getValue()
            && Registries.ITEM.getId(stack.getItem()).getPath().toLowerCase(Locale.ROOT).contains("spear")) {
            return true;
        }
        if (this.itemName.getValue()) {
            return stack.getName().getString().toLowerCase(Locale.ROOT).contains("spear");
        }
        return false;
    }

    public boolean shouldAnimateFirstPerson(ItemStack stack) {
        return this.firstPerson.getValue() && this.shouldAnimate(stack);
    }

    public boolean shouldAnimateThirdPerson(ItemStack stack) {
        return this.thirdPerson.getValue() && this.shouldAnimate(stack);
    }

    public boolean shouldSuppressEquip(ItemStack stack, float equipProgress) {
        return this.suppressEquip.getValue() && this.shouldAnimateFirstPerson(stack) && equipProgress > 0.0F;
    }

    public boolean shouldUseAnimate(ItemStack stack) {
        return this.useAnimation.getValue() && this.shouldAnimateFirstPerson(stack);
    }

    public boolean isFallbackUseActive() {
        return this.viaUseFallback.getValue() && this.fallbackUseTicks > 0;
    }

    public float getFallbackUseTicks(float tickDelta) {
        return Math.max(0.0F, (float) this.fallbackUseTicks + tickDelta);
    }

    public boolean shouldTransformHeldItem(ItemStack stack) {
        return this.itemTransform.getValue() && this.shouldAnimateThirdPerson(stack);
    }

    /** 返回自定义挥砍时长；-1 表示不接管。 */
    public int getSwingTicks(LivingEntity entity) {
        return this.swingDuration.getValue() && entity != null && this.shouldAnimate(entity.getMainHandStack())
            ? Math.max(1, this.getSpearProfile(entity.getMainHandStack()).swingTicks())
            : -1;
    }

    public boolean shouldAllowSprint(LivingEntity entity) {
        return !this.grimSafe.getValue()
            && this.allowSprint.getValue()
            && entity != null
            && entity.isUsingItem()
            && this.shouldAnimate(entity.getActiveItem());
    }

    public boolean shouldReplaceModel(ItemStack stack) {
        return this.model.getValue() && this.shouldAnimate(stack);
    }

    /** 按手持模式挑选物品栏模型或手持模型。 */
    public Identifier getModelId(ItemStack stack, ModelTransformationMode mode) {
        String material = this.getSpearMaterial(stack);
        boolean inHand = mode == ModelTransformationMode.THIRD_PERSON_LEFT_HAND
            || mode == ModelTransformationMode.THIRD_PERSON_RIGHT_HAND
            || mode == ModelTransformationMode.FIRST_PERSON_LEFT_HAND
            || mode == ModelTransformationMode.FIRST_PERSON_RIGHT_HAND;
        return Identifier.of("minecraft", "item/" + material + "_spear" + (inHand ? "_in_hand" : ""));
    }

    /** 从物品 ID + 显示名推断材质，识别不到时按铁质处理。 */
    public String getSpearMaterial(ItemStack stack) {
        String text = "";
        if (stack != null && !stack.isEmpty()) {
            text = Registries.ITEM.getId(stack.getItem()).getPath() + " " + stack.getName().getString();
        }
        text = text.toLowerCase(Locale.ROOT);
        if (text.contains("wood")) {
            return "wooden";
        } else if (text.contains("stone")) {
            return "stone";
        } else if (text.contains("copper")) {
            return "copper";
        } else if (text.contains("gold")) {
            return "golden";
        } else if (text.contains("diamond")) {
            return "diamond";
        } else {
            return text.contains("netherite") ? "netherite" : "iron";
        }
    }

    // =====================================================================
    // 音效
    // =====================================================================

    public void playAttackSound(ItemStack stack, boolean hitEntity) {
        if (!this.sounds.getValue() || !this.shouldAnimate(stack)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastAttackSound < 120L) {
            return;
        }
        this.lastAttackSound = now;
        boolean wooden = this.getSpearMaterial(stack).equals("wooden");
        this.playSound(wooden ? SPEAR_WOOD_ATTACK : SPEAR_ATTACK, 1.0F);
        if (hitEntity && this.hitSounds.getValue()) {
            this.playSound(wooden ? SPEAR_WOOD_HIT : SPEAR_HIT, 1.0F);
        }
    }

    public void playUseSound(ItemStack stack) {
        if (!this.sounds.getValue() || !this.useSounds.getValue() || !this.shouldAnimate(stack)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastUseSound < 250L) {
            return;
        }
        this.lastUseSound = now;
        this.playSound(this.getSpearMaterial(stack).equals("wooden") ? SPEAR_WOOD_USE : SPEAR_USE, 1.0F);
    }

    /** 蓄力到阈值后播放突刺音（900ms 节流）。 */
    public void tickUseSound(LivingEntity entity) {
        if (!this.sounds.getValue() || entity == null) {
            return;
        }
        ItemStack stack = entity.isUsingItem() ? entity.getActiveItem() : entity.getMainHandStack();
        int elapsed = entity.isUsingItem() ? entity.getItemUseTime() : this.fallbackUseTicks;
        if (!this.shouldAnimate(stack) || elapsed < Math.max(1, (int) this.getSpearProfile(stack).delayTicks())) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - this.lastLungeSound >= 900L) {
            this.lastLungeSound = now;
            this.playSound(SPEAR_LUNGE, 1.0F);
        }
    }

    private void playSound(SoundEvent sound, float pitch) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (sound != null && mc.getSoundManager() != null) {
            mc.getSoundManager().play(PositionedSoundInstance.master(sound, pitch));
        }
    }

    // =====================================================================
    // 第一人称动画
    // =====================================================================

    /** 第一人称突刺：整段挥砍进度里前冲 + 俯压 + 回拉。 */
    public void applyStabAnimation(MatrixStack matrices, float swingProgress, ItemStack stack) {
        float amount = this.strength.getValueFloat();
        if (amount <= 0.0F) {
            return;
        }
        float lunge = -(MathHelper.sin((float) Math.PI * MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.0F, 0.05F), 0.0F, 1.0F)) - 1.0F) / 2.0F;
        float thrust = MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.05F, 0.2F), 0.0F, 1.0F);
        thrust *= thrust;
        float recover = MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.4F, 1.0F), 0.0F, 1.0F);
        recover = easeOutExpo(recover);

        boolean trident = stack != null && stack.isOf(Items.TRIDENT);
        matrices.translate(
            amount * recover * 0.1F * (lunge - thrust),
            amount * -0.075F * (lunge - recover),
            amount * ((trident ? -0.4F * (lunge - recover) : 0.0F) + 0.65F * (lunge - thrust))
        );
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(amount * -(trident ? 50.0F : 70.0F) * (lunge - recover)));
        matrices.translate(0.0F, 0.0F, amount * -0.25F * (recover - thrust));
    }

    public float getThirdPersonSwing(float swingProgress) {
        float lunge = -(MathHelper.sin((float) Math.PI * MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.0F, 0.05F), 0.0F, 1.0F)) - 1.0F) / 2.0F;
        float thrust = MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.05F, 0.2F), 0.0F, 1.0F);
        thrust *= thrust;
        float recover = easeOutExpo(MathHelper.clamp(MathHelper.getLerpProgress(swingProgress, 0.4F, 1.0F), 0.0F, 1.0F));
        return this.strength.getValueFloat() * (90.0F * lunge - 120.0F * thrust + 30.0F * recover) * (float) (Math.PI / 180.0);
    }

    /** 第一人称「举矛蓄力」动画：抬手、正弦摆动、下压。 */
    public void applyFirstPersonUseAnimation(MatrixStack matrices, LivingEntity entity, Arm arm, ItemStack stack, float useTicks) {
        float amount = this.strength.getValueFloat();
        if (amount <= 0.0F || entity == null) {
            return;
        }
        int side = arm == Arm.RIGHT ? 1 : -1;
        HoldUpAnimation anim = this.getHoldUpAnimation(useTicks, stack);
        matrices.translate((float) side * 0.56F, -0.52F, -0.72F);
        matrices.translate(
            amount * (float) side
                * (anim.raiseProgress() * 0.15F + anim.raiseProgressEnd() * -0.05F
                    + anim.swayProgress() * -0.1F + anim.swayScaleSlow() * 0.005F),
            amount * (anim.raiseProgress() * -0.075F + anim.raiseProgressMiddle() * 0.075F + anim.swayScaleFast() * 0.01F),
            amount * (anim.raiseProgressStart() * 0.05F + anim.raiseProgressEnd() * -0.05F + anim.swayScaleSlow() * 0.005F)
        );

        float ease = anim.raiseProgress();
        if (ease < 0.5F) {
            ease = 4.0F * ease * ease * (7.189819F * ease - 2.5949094F) / 2.0F;
        } else {
            float t = 2.0F * ease - 2.0F;
            ease = (t * t * (3.5949094F * t + 2.5949094F) + 2.0F) / 2.0F;
        }

        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(
            amount * (-65.0F * ease - 35.0F * (1.0F - anim.lowerProgress())
                + 100.0F * anim.raiseBackProgress() + -0.5F * anim.swayScaleFast())
        ), 0.0F, 0.1F, 0.0F);
        matrices.multiply(RotationAxis.NEGATIVE_Y.rotationDegrees(
            amount * (float) side
                * (-90.0F * MathHelper.clamp(MathHelper.getLerpProgress(anim.raiseProgress(), 0.5F, 0.55F), 0.0F, 1.0F)
                    + 90.0F * anim.swayProgress()
                    + 2.0F * anim.swayScaleSlow())
        ), (float) side * 0.15F, 0.0F, 0.0F);
    }

    // =====================================================================
    // 第三人称动画
    // =====================================================================

    public void applyThirdPersonHeldItemAnimation(MatrixStack matrices, LivingEntity entity, ItemStack stack, Arm arm) {
        if (!this.shouldTransformHeldItem(stack) || entity == null) {
            return;
        }
        float amount = this.strength.getValueFloat();
        float tickDelta = this.getTickDelta();

        // 挥砍过程：手臂前推 + 上抬
        if (entity.handSwingProgress > 0.0F && entity.getMainArm() == arm) {
            float pivot = 0.125F;
            float progress = entity.isUsingItem() ? 1.0F : entity.getHandSwingProgress(tickDelta);
            float thrust = MathHelper.clamp(MathHelper.getLerpProgress(progress, 0.05F, 0.2F), 0.0F, 1.0F);
            thrust *= thrust;
            float recover = easeOutExpo(MathHelper.clamp(MathHelper.getLerpProgress(progress, 0.4F, 1.0F), 0.0F, 1.0F));
            matrices.multiply(RotationAxis.NEGATIVE_X.rotationDegrees(amount * 70.0F * (thrust - recover)), 0.0F, -pivot, pivot);
            matrices.translate(0.0F, amount * this.getSpearProfile(stack).forwardMovement() * (thrust - recover), 0.0F);
        }

        // 蓄力：副手与主手同一物品时，整段举矛后坐
        if (entity.isUsingItem() && ItemStack.areEqual(entity.getActiveItem(), stack)) {
            float useTicks = (float) stack.getMaxUseTime(entity) - ((float) entity.getItemUseTimeLeft() - tickDelta + 1.0F);
            if (useTicks <= 0.0F) {
                return;
            }
            HoldUpAnimation anim = this.getHoldUpAnimation(useTicks, stack);
            int side = arm == Arm.RIGHT ? 1 : -1;
            float back = 1.0F - anim.raiseProgress() - 1.0F;
            back = 1.0F - (1.0F + 2.70158F * back * back * back + 1.70158F * MathHelper.square(back));
            matrices.translate(0.0F, 0.0F, amount * -this.getSpearProfile(stack).forwardMovement() * (back - anim.raiseBackProgress()));
            matrices.multiply(RotationAxis.NEGATIVE_X.rotationDegrees(
                amount * (anim.raiseProgress() * 70.0F - anim.raiseBackProgress() * 70.0F)), 0.0F, -0.03125F, 0.125F);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(
                amount * (anim.raiseProgress() * (float) side * 90.0F - anim.swayProgress() * (float) side * 90.0F)), 0.0F, 0.0F, 0.125F);
        }
    }

    // =====================================================================
    // 每 tick：使用动画兜底
    // =====================================================================

    @EventListener
    public void onTick(ClientTickEvent event) {
        if (!event.isPost()) {
            return;
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options == null || !this.viaUseFallback.getValue()) {
            return;
        }
        boolean pressing = mc.options.useKey.isPressed() && this.shouldUseAnimate(mc.player.getMainHandStack());
        boolean using = mc.player.isUsingItem()
            && (this.shouldUseAnimate(mc.player.getActiveItem()) || this.shouldUseAnimate(mc.player.getMainHandStack()));
        if (!pressing && !using && this.fallbackKeepAliveTicks <= 0) {
            this.fallbackUseTicks = 0;
            this.fallbackKeepAliveTicks = 0;
            return;
        }
        this.fallbackUseTicks++;
        if (!pressing && !using) {
            this.fallbackKeepAliveTicks--;
        } else {
            this.fallbackKeepAliveTicks = 6;
        }
        if (this.fallbackUseTicks == 1) {
            this.playUseSound(mc.player.getMainHandStack());
        }
    }

    // =====================================================================
    // 动画参数计算
    // =====================================================================

    public HoldUpAnimation getHoldUpAnimation(float useTicks) {
        return this.getHoldUpAnimation(useTicks, SpearProfile.IRON);
    }

    public HoldUpAnimation getHoldUpAnimation(float useTicks, ItemStack stack) {
        return this.getHoldUpAnimation(useTicks, this.getSpearProfile(stack));
    }

    /**
     * 把蓄力时间轴拆成 10 个通道，供第一/第三人称动画混合使用。
     * 时间轴：0~delay 抬起，delay+dismount~delay+knockback 后坐，delay+damage 结束。
     */
    private HoldUpAnimation getHoldUpAnimation(float useTicks, SpearProfile profile) {
        float delay = profile.delayTicks();
        float dismountEnd = delay + profile.dismountTicks();
        float knockbackEnd = delay + profile.knockbackTicks();
        float damageEnd = delay + profile.damageTicks();

        float raise = delay <= 0.0F ? 1.0F : MathHelper.clamp(MathHelper.getLerpProgress(useTicks, 0.0F, delay), 0.0F, 1.0F);
        float raiseStart = MathHelper.clamp(MathHelper.getLerpProgress(raise, 0.0F, 0.5F), 0.0F, 1.0F);
        float raiseMiddle = MathHelper.clamp(MathHelper.getLerpProgress(raise, 0.5F, 0.8F), 0.0F, 1.0F);
        float raiseEnd = MathHelper.clamp(MathHelper.getLerpProgress(raise, 0.8F, 1.0F), 0.0F, 1.0F);
        float lower = MathHelper.clamp(MathHelper.getLerpProgress(useTicks, dismountEnd, knockbackEnd), 0.0F, 1.0F);
        float ease = MathHelper.clamp(MathHelper.getLerpProgress(useTicks, knockbackEnd, damageEnd - 5.0F), 0.0F, 1.0F);
        if (ease > 0.0F && ease < 1.0F) {
            double wave = Math.sin((20.0 * (double) ease - 11.125) * Math.PI * 4.0 / 9.0);
            ease = ease < 0.5F
                ? (float) (-(Math.pow(2.0, 20.0 * (double) ease - 10.0) * wave) / 2.0)
                : (float) (Math.pow(2.0, -20.0 * (double) ease + 10.0) * wave / 2.0 + 1.0);
        }
        ease = 1.0F - ease * ease * ease;
        float damage = MathHelper.clamp(MathHelper.getLerpProgress(useTicks, damageEnd - 5.0F, damageEnd), 0.0F, 1.0F);

        float bounce = 2.0F * (float) Math.sqrt(1.0 + (double) MathHelper.square(1.0F - lower))
            - 2.0F * (-((float) Math.sqrt(1.0 - (double) (lower * lower))) + 1.0F);
        float swaySlow = MathHelper.sin(useTicks * 19.0F * (float) (Math.PI / 180.0));
        float swayFast = MathHelper.cos(useTicks * 30.0F * (float) (Math.PI / 180.0));
        float fade = Math.clamp((1.0F - useTicks / Math.max(Math.max(dismountEnd, knockbackEnd), damageEnd)) * 20.0F, 0.0F, 1.0F) * (2.9F - bounce);

        return new HoldUpAnimation(raise, raiseStart, raiseMiddle, raiseEnd, lower, ease, damage, bounce, swaySlow * fade, swayFast * fade);
    }

    private SpearProfile getSpearProfile(ItemStack stack) {
        return switch (this.getSpearMaterial(stack)) {
            case "wooden" -> SpearProfile.WOODEN;
            case "stone" -> SpearProfile.STONE;
            case "copper" -> SpearProfile.COPPER;
            case "golden" -> SpearProfile.GOLDEN;
            case "diamond" -> SpearProfile.DIAMOND;
            case "netherite" -> SpearProfile.NETHERITE;
            default -> SpearProfile.IRON;
        };
    }

    /** easeOutExpo：起手快、收尾慢。 */
    private static float easeOutExpo(float t) {
        if (t < 0.5F) {
            return t == 0.0F ? 0.0F : (float) (Math.pow(2.0, (double) (20.0F * t - 10.0F)) / 2.0);
        }
        return t == 1.0F ? 1.0F : (float) ((2.0 - Math.pow(2.0, (double) (-20.0F * t + 10.0F))) / 2.0);
    }

    public float getTickDelta() {
        return MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(true);
    }

    /** 蓄力动画的 10 个通道。 */
    public record HoldUpAnimation(
        float raiseProgress,
        float raiseProgressStart,
        float raiseProgressMiddle,
        float raiseProgressEnd,
        float swayProgress,
        float lowerProgress,
        float raiseBackProgress,
        float swayIntensity,
        float swayScaleSlow,
        float swayScaleFast
    ) {
    }

    /** 各材质的挥砍时长与蓄力时间轴（单位 tick）。 */
    private record SpearProfile(
        int swingTicks,
        float delayTicks,
        float dismountTicks,
        float knockbackTicks,
        float damageTicks,
        float forwardMovement
    ) {
        private static final SpearProfile WOODEN = new SpearProfile(13, 15.0F, 100.0F, 120.0F, 300.0F, 0.38F);
        private static final SpearProfile STONE = new SpearProfile(15, 14.0F, 90.0F, 110.0F, 275.0F, 0.38F);
        private static final SpearProfile COPPER = new SpearProfile(17, 13.0F, 80.0F, 100.0F, 250.0F, 0.38F);
        private static final SpearProfile GOLDEN = new SpearProfile(19, 14.0F, 70.0F, 110.0F, 275.0F, 0.38F);
        private static final SpearProfile IRON = new SpearProfile(19, 12.0F, 50.0F, 90.0F, 225.0F, 0.38F);
        private static final SpearProfile DIAMOND = new SpearProfile(21, 10.0F, 60.0F, 80.0F, 200.0F, 0.38F);
        private static final SpearProfile NETHERITE = new SpearProfile(23, 8.0F, 50.0F, 70.0F, 175.0F, 0.38F);
    }
}
