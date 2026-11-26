// 反编译来源：CFR 0.152
package team.tcp.core.impl;

import team.tcp.tcp;
import team.tcp.api.events.impl.Render2DEvent;
import team.tcp.api.events.impl.Render3DEvent;
import team.tcp.api.utils.TranslationDict;
import team.tcp.api.utils.Wrapper;
import team.tcp.api.utils.path.BaritoneUtil;
import team.tcp.api.utils.PerfMeter;
import team.tcp.api.utils.render.Render2DUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.render.TextUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.client.AntiCheat;
import team.tcp.mod.modules.impl.client.BaritoneModule;
import team.tcp.mod.modules.impl.client.ClickGui;
import team.tcp.mod.modules.impl.client.ChatOptimize;
import team.tcp.mod.modules.impl.client.ClientSetting;
import team.tcp.mod.modules.impl.client.CoordProtect;
import team.tcp.mod.modules.impl.client.DynamicIsland;
import team.tcp.mod.modules.impl.client.Fonts;
import team.tcp.mod.modules.impl.client.Perf;
import team.tcp.mod.modules.impl.client.BackPackHUD;
import team.tcp.mod.modules.impl.client.HUD;
import team.tcp.mod.modules.impl.client.ItemsCounter;
import team.tcp.mod.modules.impl.client.TextRadar;
import team.tcp.mod.modules.impl.combat.AntiCrawl;
import team.tcp.mod.modules.impl.combat.AntiPhase;
import team.tcp.mod.modules.impl.combat.AntiRegear;
import team.tcp.mod.modules.impl.combat.AntiWeak;
import team.tcp.mod.modules.impl.combat.Aura;
import team.tcp.mod.modules.impl.combat.AutoAnchor;
import team.tcp.mod.modules.impl.combat.AutoCrystal;
import team.tcp.mod.modules.impl.combat.AutoCrystalPlus;
import team.tcp.mod.modules.impl.combat.AutoMend;
import team.tcp.mod.modules.impl.combat.AutoPush;
import team.tcp.mod.modules.impl.combat.AutoRegear;
import team.tcp.mod.modules.impl.combat.AutoTrap;
import team.tcp.mod.modules.impl.combat.AutoWeb;
import team.tcp.mod.modules.impl.combat.Blocker;
import team.tcp.mod.modules.impl.combat.Breaker;
import team.tcp.mod.modules.impl.combat.Burrow;
import team.tcp.mod.modules.impl.combat.CevBreaker;
import team.tcp.mod.modules.impl.combat.Criticals;
import team.tcp.mod.modules.impl.combat.CrystalBreak;
import team.tcp.mod.modules.impl.combat.HoleFiller;
import team.tcp.mod.modules.impl.combat.Offhand;
import team.tcp.mod.modules.impl.combat.PearlIntercept;
import team.tcp.mod.modules.impl.combat.PistonCrystal;
import team.tcp.mod.modules.impl.combat.Quiver;
import team.tcp.mod.modules.impl.combat.ReboundSpear;
import team.tcp.mod.modules.impl.combat.SelfTrap;
import team.tcp.mod.modules.impl.combat.Surround;
import team.tcp.mod.modules.impl.exploit.Analysis;
import team.tcp.mod.modules.impl.exploit.AntiHunger;
import team.tcp.mod.modules.impl.exploit.AntiPacket;
import team.tcp.mod.modules.impl.exploit.BedrockPhase;
import team.tcp.mod.modules.impl.exploit.Blink;
import team.tcp.mod.modules.impl.exploit.BowBomb;
import team.tcp.mod.modules.impl.exploit.ChorusControl;
import team.tcp.mod.modules.impl.exploit.ChunkESP;
import team.tcp.mod.modules.impl.exploit.Clip;
import team.tcp.mod.modules.impl.exploit.CrossBowFire;
import team.tcp.mod.modules.impl.exploit.InfiniteTrident;
import team.tcp.mod.modules.impl.exploit.MaceSpoof;
import team.tcp.mod.modules.impl.exploit.NoResourcePack;
import team.tcp.mod.modules.impl.exploit.PacketControl;
import team.tcp.mod.modules.impl.exploit.Phase;
import team.tcp.mod.modules.impl.exploit.PingSpoof;
import team.tcp.mod.modules.impl.exploit.RocketExtend;
import team.tcp.mod.modules.impl.exploit.ServerLagger;
import team.tcp.mod.modules.impl.exploit.SkinFlicker;
import team.tcp.mod.modules.impl.exploit.TeleportLogger;
import team.tcp.mod.modules.impl.exploit.XCarry;
import team.tcp.mod.modules.impl.misc.AssistDupe;
import team.tcp.mod.modules.impl.misc.AutoEZ;
import team.tcp.mod.modules.impl.misc.AutoKit;
import team.tcp.mod.modules.impl.misc.SnifferFeeder;
import team.tcp.mod.modules.impl.misc.AutoLog;
import team.tcp.mod.modules.impl.misc.AutoQueue;
import team.tcp.mod.modules.impl.misc.AutoReconnect;
import team.tcp.mod.modules.impl.misc.BedCrafter;
// import dev.luminous.mod.modules.impl.misc.Bot;
import team.tcp.mod.modules.impl.misc.ChatAppend;
import team.tcp.mod.modules.impl.misc.ChestStealer;
import team.tcp.mod.modules.impl.misc.ExtraTab;
import team.tcp.mod.modules.impl.misc.FakePlayer;
import team.tcp.mod.modules.impl.misc.Friend;
import team.tcp.mod.modules.impl.misc.KillEffect;
import team.tcp.mod.modules.impl.misc.LavaFiller;
import team.tcp.mod.modules.impl.misc.NoSound;
import team.tcp.mod.modules.impl.misc.NoTerrainScreen;
import team.tcp.mod.modules.impl.misc.Nuker;
import team.tcp.mod.modules.impl.misc.PacketLogger;
import team.tcp.mod.modules.impl.misc.Punctuation;
import team.tcp.mod.modules.impl.misc.ShulkerViewer;
import team.tcp.mod.modules.impl.misc.Spammer;
import team.tcp.mod.modules.impl.misc.Tips;
import team.tcp.mod.modules.impl.movement.AntiSlowFalling;
import team.tcp.mod.modules.impl.movement.AutoFollow;
import team.tcp.mod.modules.impl.movement.AntiVoid;
import team.tcp.mod.modules.impl.movement.AutoWalk;
import team.tcp.mod.modules.impl.movement.BlockStrafe;
import team.tcp.mod.modules.impl.movement.ElytraFly;
import team.tcp.mod.modules.impl.movement.ElytraFlyPath;
import team.tcp.mod.modules.impl.movement.EntityControl;
import team.tcp.mod.modules.impl.movement.FastFall;
import team.tcp.mod.modules.impl.movement.FastSwim;
import team.tcp.mod.modules.impl.movement.FastWeb;
import team.tcp.mod.modules.impl.movement.Flatten;
import team.tcp.mod.modules.impl.movement.Fly;
import team.tcp.mod.modules.impl.movement.HighJump;
import team.tcp.mod.modules.impl.movement.HoleSnap;
import team.tcp.mod.modules.impl.movement.LongJump;
import team.tcp.mod.modules.impl.movement.MovementSync;
import team.tcp.mod.modules.impl.movement.NoJumpDelay;
import team.tcp.mod.modules.impl.movement.NoSlow;
import team.tcp.mod.modules.impl.movement.PacketFly;
import team.tcp.mod.modules.impl.movement.BounceSpear;
import team.tcp.mod.modules.impl.movement.SpearAura;
import team.tcp.mod.modules.impl.movement.SafeWalk;
import team.tcp.mod.modules.impl.movement.Scaffold;
import team.tcp.mod.modules.impl.movement.Speed;
import team.tcp.mod.modules.impl.movement.SpiralScan;
import team.tcp.mod.modules.impl.movement.Sprint;
import team.tcp.mod.modules.impl.movement.Step;
import team.tcp.mod.modules.impl.movement.Strafe;
import team.tcp.mod.modules.impl.movement.VClip;
import team.tcp.mod.modules.impl.movement.Velocity;
import team.tcp.mod.modules.impl.player.AirPlace;
import team.tcp.mod.modules.impl.player.AntiEffects;
import team.tcp.mod.modules.impl.player.AutoArmor;
import team.tcp.mod.modules.impl.player.AutoPearl;
import team.tcp.mod.modules.impl.player.AutoPot;
import team.tcp.mod.modules.impl.player.AutoTool;
import team.tcp.mod.modules.impl.player.DragTransfer;
import team.tcp.mod.modules.impl.player.FastCrystal;
import team.tcp.mod.modules.impl.player.FreeLook;
import team.tcp.mod.modules.impl.player.Freecam;
import team.tcp.mod.modules.impl.player.GroundMace;
import team.tcp.mod.modules.impl.player.InteractTweaks;
import team.tcp.mod.modules.impl.player.LagMace;
import team.tcp.mod.modules.impl.player.LagSpoof;
import team.tcp.mod.modules.impl.player.NoFall;
import team.tcp.mod.modules.impl.player.PacketEat;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.mod.modules.impl.player.Replenish;
import team.tcp.mod.modules.impl.player.Sorter;
import team.tcp.mod.modules.impl.player.TimerModule;
import team.tcp.mod.modules.impl.player.VoidMace;
import team.tcp.mod.modules.impl.player.WindMace;
import team.tcp.mod.modules.impl.player.Yaw;
import team.tcp.mod.modules.impl.render.Ambience;
import team.tcp.mod.modules.impl.render.AspectRatio;
import team.tcp.mod.modules.impl.render.BreakESP;
import team.tcp.mod.modules.impl.render.CameraClip;
import team.tcp.mod.modules.impl.render.Chams;
import team.tcp.mod.modules.impl.render.Crosshair;
import team.tcp.mod.modules.impl.render.ESP;
import team.tcp.mod.modules.impl.render.Fov;
import team.tcp.mod.modules.impl.render.HighLight;
import team.tcp.mod.modules.impl.render.HoleESP;
import team.tcp.mod.modules.impl.render.LogoutSpots;
import team.tcp.mod.modules.impl.render.LowHealth;
import team.tcp.mod.modules.impl.render.MotionCamera;
import team.tcp.mod.modules.impl.render.NameTags;
import team.tcp.mod.modules.impl.render.NoRender;
import team.tcp.mod.modules.impl.render.PhaseESP;
import team.tcp.mod.modules.impl.render.PlaceRender;
import team.tcp.mod.modules.impl.render.PopChams;
import team.tcp.mod.modules.impl.render.ShaderModule;
import team.tcp.mod.modules.impl.render.TotemParticle;
import team.tcp.mod.modules.impl.render.TargetHud;
import team.tcp.mod.modules.impl.render.Tracers;
import team.tcp.mod.modules.impl.render.Trajectories;
import team.tcp.mod.modules.impl.render.ViewModel;
import team.tcp.mod.modules.impl.render.Xray;
import team.tcp.mod.modules.impl.render.Zoom;
import team.tcp.mod.modules.impl.render.SpearFix;
import team.tcp.mod.modules.settings.Setting;
import team.tcp.mod.modules.settings.impl.BindSetting;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import org.lwjgl.opengl.GL11;

public class ModuleManager
implements Wrapper {
    private final ArrayList<Module> modules = new ArrayList();
    private final ArrayList<ToggleBanner> toggleBanners = new ArrayList();

    /**
     * ClickGUI 模块展示顺序（元素为模块内部名 {@code getName()}，按分类依次排列）。
     *
     * 原先面板按 {@code getName()} 字母序排列，无法体现策划的排列顺序，改为显式顺序表：
     * 索引越小越靠前；不在表内的模块（如后续新增、尚未纳入清单的）排在最后。
     *
     * 维护提示：模块分类由各模块构造函数的 {@code Module.Category} 决定，
     * 本表只负责「同一分类内谁在前谁在后」；新增模块时把名字追加到对应分类段落即可。
     */
    private static final List<String> DISPLAY_ORDER = List.of(
        // Combat
        "AntiCrawl", "AntiPhase", "AntiRegear", "AntiWeak", "Aura", "AutoAnchor", "AutoCrystal",
        "AutoCrystalPlus", "AutoMend", "AutoPush", "AutoRegear", "AutoTrap", "AutoWeb", "Blocker",
        "Breaker", "Burrow", "CevBreaker", "Criticals", "CrystalBreak", "FastCrystal", "GroundMace",
        "HoleFiller", "HoleSnap", "LagMace", "Offhand", "PearlIntercept", "PistonCrystal", "Quiver", "ReboundSpear",
        "SelfTrap", "SpearAura", "Surround", "VoidMace", "WindMace",
        // Movement
        "AntiSlowFalling", "AntiVoid", "AutoFollow", "AutoWalk", "BlockStrafe", "ElytraFly",
        "EntityControl", "FastFall", "FastSwim", "FastWeb", "Flatten", "Fly", "HighJump",
        "LongJump", "MovementSync",
        "NoJumpDelay", "NoSlow", "PacketFly", "SafeWalk", "Scaffold", "Speed", "Sprint", "Step",
        "Strafe", "VClip", "Velocity",
        // Player
        "AirPlace", "AntiEffects", "AutoArmor", "AutoLog", "AutoPearl", "AutoPot", "AutoReconnect",
        "AutoTool", "FreeLook", "Freecam", "InteractTweaks", "LagSpoof", "NoFall", "PacketEat",
        "PacketMine", "Replenish", "Sorter", "Timer", "Yaw", "DragTransfer",
        // World
        "Analysis", "BedCrafter", "ChestStealer", "ElytraFlyPath", "LavaFiller", "Nuker", "ShulkerViewer", "SpiralScan",
        // Render
        "Ambience", "AspectRatio", "BreakESP", "CameraClip", "Chams", "ChunkESP", "Crosshair", "ESP",
        "Fov", "HighLight", "HoleESP", "LogoutSpots", "LowHealth", "MotionCamera", "NameTags", "NoRender",
        "PhaseESP", "PlaceRender", "PopChams", "Shader", "SpearFix", "TargetHud", "TotemParticle", "Tracers",
        "Trajectories", "ViewModel", "Xray", "Zoom",
        // Exploit
        "AntiHunger", "AntiPacket", "AssistDupe", "BedrockPhase", "Blink", "BowBomb", "ChorusControl",
        "Clip", "CrossBowFire", "InfiniteTrident", "MaceSpoof", "NoResourcePack", "PacketControl",
        "Phase", "PingSpoof", "RocketExtend", "ServerLagger", "SkinFlicker", "TeleportLogger", "XCarry",
        // Misc
        "AutoEZ", "AutoKit", "AutoQueue", "ChatAppend", "ExtraTab", "FakePlayer", "Friend", "KillEffect",
        "SnifferFeeder",
        "NoSound", "NoTerrainScreen", "PacketLogger", "Punctuation", "Spammer", "Tips",
        // Client
        "AntiCheat", "BackPackHUD", "Baritone", "ChatOptimize", "ClickGui", "ClientSetting", "CoordProtect",
        "DynamicIsland", "Fonts", "HUD", "Items",
        "TextRadar"
    );

    public ArrayList<Module> getModules() {
        return this.modules;
    }

    public ModuleManager() {
        this.init();
    }

    public void init() {
        // ⚠️ 这个判断是 BaritoneModule 的**唯一加载入口**：该类直接引用 baritone.api.* 类型，
        // 而 Baritone 是可选依赖（没装就必须完全不加载它，否则 NoClassDefFoundError）。
        // 详见 BaritoneModule 的类注释与问题清单 #16——新增入口请走 BaritoneUtil 的软桥接方法。
        if (BaritoneUtil.loaded) {
            this.addModule(new BaritoneModule());
        }
        this.addModule(new AutoKit());
        this.addModule(new SnifferFeeder());
        this.addModule(new Fonts());
        // HUD 编辑入口（客户端列表）：打开只列 HUD 元素的新界面
        this.addModule(new team.tcp.mod.modules.impl.client.EnterHud());
        this.addModule(new NoTerrainScreen());
        this.addModule(new AutoCrystal());
        this.addModule(new AutoCrystalPlus());
        this.addModule(new Ambience());
        this.addModule(new AntiHunger());
        this.addModule(new AutoFollow());
        this.addModule(new AntiVoid());
        this.addModule(new AutoWalk());
        this.addModule(new ElytraFlyPath());
        this.addModule(new VClip());
        this.addModule(new ExtraTab());
        this.addModule(new Analysis());
        this.addModule(new BedrockPhase());
        this.addModule(new AntiSlowFalling());
        this.addModule(new AssistDupe());
        this.addModule(new AntiWeak());
        this.addModule(new BedCrafter());
        this.addModule(new Friend());
        this.addModule(new AspectRatio());
        this.addModule(new ChunkESP());
        this.addModule(new Aura());
        this.addModule(new PistonCrystal());
        this.addModule(new PearlIntercept());
        this.addModule(new AutoAnchor());
        this.addModule(new PhaseESP());
        this.addModule(new AutoArmor());
        this.addModule(new Breaker());
        this.addModule(new AutoLog());
        this.addModule(new AutoEZ());
        this.addModule(new SelfTrap());
        this.addModule(new Sorter());
        this.addModule(new ChestStealer());
        this.addModule(new AutoMend());
        this.addModule(new AutoPot());
        this.addModule(new FastCrystal());
        this.addModule(new AutoPush());
        this.addModule(new Offhand());
        this.addModule(new Nuker());
        this.addModule(new AutoTrap());
        this.addModule(new AutoWeb());
        this.addModule(new Blink());
        this.addModule(new ChorusControl());
        this.addModule(new BlockStrafe());
        this.addModule(new FastSwim());
        this.addModule(new Blocker());
        this.addModule(new Quiver());
        this.addModule(new ReboundSpear());
        this.addModule(new BowBomb());
        this.addModule(new CrossBowFire());
        this.addModule(new BreakESP());
        this.addModule(new Burrow());
        this.addModule(new Punctuation());
        this.addModule(new MaceSpoof());
        this.addModule(new CameraClip());
        this.addModule(new ChatAppend());
        this.addModule(new ClickGui());
        this.addModule(new CoordProtect());
        this.addModule(new ChatOptimize());
        this.addModule(new InfiniteTrident());
        this.addModule(new AutoRegear());
        this.addModule(new LavaFiller());
        this.addModule(new AntiPhase());
        this.addModule(new Clip());
        this.addModule(new AntiCheat());
        this.addModule(new ItemsCounter());
        this.addModule(new Fov());
        this.addModule(new Criticals());
        this.addModule(new CevBreaker());
        this.addModule(new CrystalBreak());
        this.addModule(new Crosshair());
        this.addModule(new Chams());
        this.addModule(new AntiPacket());
        this.addModule(new AutoReconnect());
        this.addModule(new AutoQueue());
        this.addModule(new ESP());
        this.addModule(new HoleESP());
        this.addModule(new Tracers());
        this.addModule(new MovementSync());
        this.addModule(new ElytraFly());
        this.addModule(new SpearAura());
        this.addModule(new BounceSpear());
        this.addModule(new PacketLogger());
        this.addModule(new TeleportLogger());
        this.addModule(new SkinFlicker());
        this.addModule(new SpearFix());
        this.addModule(new EntityControl());
        this.addModule(new NameTags());
        this.addModule(new TargetHud());
        this.addModule(new LowHealth());
        this.addModule(new ShulkerViewer());
        this.addModule(new PingSpoof());
        this.addModule(new FakePlayer());
        this.addModule(new Spammer());
        this.addModule(new MotionCamera());
        this.addModule(new HighLight());
        this.addModule(new FastFall());
        this.addModule(new FastWeb());
        this.addModule(new Flatten());
        this.addModule(new Fly());
        this.addModule(new Yaw());
        this.addModule(new Freecam());
        this.addModule(new FreeLook());
        this.addModule(new TimerModule());
        this.addModule(new Tips());
        this.addModule(new ClientSetting());
        this.addModule(new TextRadar());
        this.addModule(new BackPackHUD());
        this.addModule(new HUD());
        this.addModule(new DynamicIsland());
        this.addModule(new NoResourcePack());
        this.addModule(new RocketExtend());
        this.addModule(new HoleFiller());
        this.addModule(new HoleSnap());
        this.addModule(new LogoutSpots());
        this.addModule(new AutoTool());
        this.addModule(new Trajectories());
        this.addModule(new KillEffect());
        this.addModule(new AutoPearl());
        this.addModule(new AntiEffects());
        this.addModule(new NoFall());
        this.addModule(new LagSpoof());
        this.addModule(new NoRender());
        this.addModule(new NoSlow());
        this.addModule(new NoSound());
        this.addModule(new AirPlace());
        this.addModule(new Xray());
        this.addModule(new PacketEat());
        this.addModule(new PacketFly());
        this.addModule(new PacketMine());
        this.addModule(new PacketControl());
        this.addModule(new Phase());
        this.addModule(new PlaceRender());
        this.addModule(new InteractTweaks());
        this.addModule(new PopChams());
        this.addModule(new Replenish());
        this.addModule(new DragTransfer());
        this.addModule(new Perf());
        // 重锤系列：迁移自 AlienV4-Modify-0.9.8，逻辑未改动
        this.addModule(new LagMace());
        this.addModule(new WindMace());
        this.addModule(new VoidMace());
        this.addModule(new GroundMace());
        this.addModule(new ServerLagger());
        this.addModule(new Scaffold());
        this.addModule(new ShaderModule());
        this.addModule(new AntiCrawl());
        this.addModule(new AntiRegear());
        this.addModule(new SafeWalk());
        this.addModule(new NoJumpDelay());
        this.addModule(new Speed());
        this.addModule(new SpiralScan());
        this.addModule(new Sprint());
        this.addModule(new Strafe());
        this.addModule(new Step());
        this.addModule(new HighJump());
        this.addModule(new LongJump());
        this.addModule(new Surround());
        this.addModule(new TotemParticle());
        this.addModule(new Velocity());
        this.addModule(new ViewModel());
        this.addModule(new XCarry());
        this.addModule(new Zoom());
        this.modules.sort(Comparator.comparingInt((Module module) -> {
            int index = DISPLAY_ORDER.indexOf(module.getName());
            return index < 0 ? Integer.MAX_VALUE : index;
        }));
    }

    public void onKeyReleased(int eventKey) {
        if (eventKey == -1 || eventKey == 0) {
            return;
        }
        this.handleKeyEvent(eventKey, false);
    }

    public void onKeyPressed(int eventKey) {
        if (eventKey == -1 || eventKey == 0) {
            return;
        }
        this.handleKeyEvent(eventKey, true);
    }

    private void handleKeyEvent(int key, boolean isPressed) {
        for (Module module : this.modules) {
            BindSetting bindSetting = module.getBindSetting();
            if (bindSetting.getValue() == key) {
                if (isPressed && ModuleManager.mc.currentScreen == null) {
                    module.toggle();
                    bindSetting.holding = true;
                } else if (!isPressed && bindSetting.isHoldEnable() && bindSetting.holding) {
                    module.toggle();
                    bindSetting.holding = false;
                }
            }
            for (Setting setting : module.getSettings()) {
                BindSetting bind;
                if (!(setting instanceof BindSetting) || (bind = (BindSetting)setting).getValue() != key) continue;
                bind.setPressed(isPressed);
            }
        }
    }

    public void onLogin() {
        for (Module module : this.modules) {
            if (!module.isOn()) continue;
            module.onLogin();
        }
    }

    public void onLogout() {
        for (Module module : this.modules) {
            if (!module.isOn()) continue;
            module.onLogout();
        }
    }

    public void onRender2D(DrawContext drawContext) {
        // [性能·第 9 轮] 2D 叠加层统一合批。
        //
        // 每个模块<b>画之前</b>先提交上一个模块攒下的纯色几何 —— 这样模块之间不会互相盖；
        // 而模块自己内部的矩形仍然能合并成一次绘制调用（面板底、描边、分隔线这类）。
        // 模块内部若有原版绘制（文字 / 物品图标 / 剪刀），那些调用点各自埋了 flushBatch。
        Render2DUtil.setBatchAllowed(ClientSetting.INSTANCE.batchRender.getValue());
        Render2DUtil.beginBatch();
        // 性能诊断：量出"我们自己的 HUD"这一帧花了多少毫秒（PerfMeter 只做 long 运算，不分配）
        long perfStart = System.nanoTime();
        try {
        block5: {
            for (Module module : this.modules) {
                if (!module.isOn()) continue;
                Render2DUtil.flushBatch();
                try {
                    module.onRender2D(drawContext, mc.getRenderTickCounter().getTickDelta(true));
                }
                catch (Exception e) {
                    e.printStackTrace();
                    if (!ClientSetting.INSTANCE.debug.getValue()) continue;
                    CommandManager.sendMessage(TranslationDict.tr("\u00a74An error has occurred (", "\u00a74\u53d1\u751f\u9519\u8bef (") + module.getName() + TranslationDict.tr(" [onRender2D]) Message: [", " [onRender2D]) \u6d88\u606f: [") + e.getMessage() + "]");
                }
            }
            try {
                tcp.EVENT_BUS.post(Render2DEvent.get(drawContext, mc.getRenderTickCounter().getTickDelta(true)));
            }
            catch (Exception e) {
                e.printStackTrace();
                if (!ClientSetting.INSTANCE.debug.getValue()) break block5;
                CommandManager.sendMessage(TranslationDict.tr("\u00a74An error has occurred (Render3DEvent) Message: [", "\u00a74\u53d1\u751f\u9519\u8bef (Render3DEvent) \u6d88\u606f: [") + e.getMessage() + "]");
            }
        }
        this.renderToggleBanners(drawContext);
        } finally {
            Render2DUtil.endBatch();
            PerfMeter.recordHud(System.nanoTime() - perfStart);
        }
    }

    public void render3D(MatrixStack matrices) {
        // [性能·第 9 轮] 世界空间叠加层合批：HoleESP / BreakESP / PlaceRender 这类模块
        // 是「每个方块一个填充 + 一个描边」，盒子数量随地形复杂度变化 ——
        // 不合批时一帧上千次绘制调用，地形一复杂就掉帧。模块边界切断合批。
        //
        // begin/end 必须严格配对：用 try/finally 包住整段，
        // 任何异常（含 flushBatch 自身的）都不能让窗口挂着不放 ——
        // 挂着不放会让后续帧的几何攒进一个永不提交的缓冲，世界里的框直接消失。
        Render3DUtil.setBatchAllowed(ClientSetting.INSTANCE.batchRender3D.getValue());
        Render3DUtil.beginBatch();
        try {
        block5: {
            GL11.glEnable((int)2848);
            for (Module module : this.modules) {
                if (!module.isOn()) continue;
                Render3DUtil.flushBatch();
                try {
                    module.onRender3D(matrices);
                }
                catch (Exception e) {
                    e.printStackTrace();
                    if (!ClientSetting.INSTANCE.debug.getValue()) continue;
                    CommandManager.sendMessage(TranslationDict.tr("\u00a74An error has occurred (", "\u00a74\u53d1\u751f\u9519\u8bef (") + module.getName() + TranslationDict.tr(" [onRender3D]) Message: [", " [onRender3D]) \u6d88\u606f: [") + e.getMessage() + "]");
                }
            }
            try {
                tcp.EVENT_BUS.post(Render3DEvent.get(matrices, mc.getRenderTickCounter().getTickDelta(true)));
            }
            catch (Exception e) {
                e.printStackTrace();
                if (!ClientSetting.INSTANCE.debug.getValue()) break block5;
                CommandManager.sendMessage(TranslationDict.tr("\u00a74An error has occurred (Render3DEvent) Message: [", "\u00a74\u53d1\u751f\u9519\u8bef (Render3DEvent) \u6d88\u606f: [") + e.getMessage() + "]");
            }
        }
        } finally {
            Render3DUtil.endBatch();
        }
        GL11.glDisable((int)2848);
    }

    /**
     * 开关横幅的接入点。
     *
     * 注意：横幅目前是<b>未实现的预留功能</b>，不是损坏的功能。
     * ClientSetting 里有完整设置组（ToggleBanner / BannerStyle / BannerStack /
     * BannerFade / BannerHold / BannerSound / BannerPitch），但渲染逻辑从未写入，
     * （此前这些设置在 GUI 里可调却毫无效果，属误导。）
     * 为避免"设置可调却毫无效果"的误导，这 7 项设置**已在 GUI 中隐藏**
     * （见 ClientSetting 里 visibility 恒 false 的那一组，问题清单 #3）。
     *
     * <p>本方法当前的消费者是<b>灵动岛</b>：模块开关时往岛上丢一张卡片。
     * 之所以接在这里、而不是让 DynamicIsland 每 tick 轮询全部模块状态，
     * 是因为 Module.enable/disable 已经在这个位置统一回调了 —— 即时，且零轮询开销。
     * 将来真要实现横幅，从这里再分发一份即可，两边互不干扰。
     */
    public void showToggleBanner(Module module, boolean enabled) {
        DynamicIsland.notifyToggle(module, enabled);
    }

    private void renderToggleBanners(DrawContext ctx) {
        this.toggleBanners.clear();
    }

    public void addModule(Module module) {
        this.modules.add(module);
    }

    public Module getModuleByName(String string) {
        for (Module module : this.modules) {
            if (!module.getName().equalsIgnoreCase(string)) continue;
            return module;
        }
        return null;
    }

    private static class ToggleBanner {
        public final String name;
        public final boolean enabled;
        public final long start;

        public ToggleBanner(String name, boolean enabled, long start) {
            this.name = name;
            this.enabled = enabled;
            this.start = start;
        }
    }
}

