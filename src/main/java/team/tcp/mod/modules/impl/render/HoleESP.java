// 反编译来源：CFR 0.152
package team.tcp.mod.modules.impl.render;

import team.tcp.tcp;
import team.tcp.api.utils.math.Timer;
import team.tcp.api.utils.render.ColorUtil;
import team.tcp.api.utils.render.Render3DUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.settings.impl.BooleanSetting;
import team.tcp.mod.modules.settings.impl.ColorSetting;
import team.tcp.mod.modules.settings.impl.SliderSetting;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Blocks;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

public class HoleESP
extends Module {
    public static HoleESP INSTANCE;
    public final SliderSetting startFade = this.add(new SliderSetting("StartFade", 5.0, 1.0, 20.0));
    public final SliderSetting getDistance = this.add(new SliderSetting("Distance", 6.0, 1.0, 20.0));
    public final SliderSetting airHeight = this.add(new SliderSetting("AirHeight", 1.0, -3.0, 3.0, 0.01));
    public final BooleanSetting airYCheck = this.add(new BooleanSetting("AirYCheck", true));
    public final SliderSetting height = this.add(new SliderSetting("Height", 1.0, -3.0, 3.0, 0.1));
    public final SliderSetting wallHeight = this.add(new SliderSetting("WallHeight", 3.0, -3.0, 3.0, 0.1));
    public final BooleanSetting sideCheck = this.add(new BooleanSetting("SideCheck", true));
    private final ColorSetting airFill = this.add(new ColorSetting("AirFill", new Color(148, 0, 0, 100)).injectBoolean(true));
    private final ColorSetting airBox = this.add(new ColorSetting("AirBox", new Color(148, 0, 0, 100)).injectBoolean(true));
    private final ColorSetting airFade = this.add(new ColorSetting("AirFade", new Color(148, 0, 0, 0)).injectBoolean(true));
    private final ColorSetting normalFill = this.add(new ColorSetting("UnsafeFill", new Color(255, 0, 0, 50)).injectBoolean(true));
    private final ColorSetting normalBox = this.add(new ColorSetting("UnsafeBox", new Color(255, 0, 0, 100)).injectBoolean(true));
    private final ColorSetting normalFade = this.add(new ColorSetting("UnsafeFade", new Color(255, 0, 0, 0)).injectBoolean(true));
    private final ColorSetting bedrockFill = this.add(new ColorSetting("SafeFill", new Color(8, 255, 79, 50)).injectBoolean(true));
    private final ColorSetting bedrockBox = this.add(new ColorSetting("SafeBox", new Color(8, 255, 79, 100)).injectBoolean(true));
    private final ColorSetting bedrockFade = this.add(new ColorSetting("SafeFade", new Color(8, 255, 79, 100)).injectBoolean(true));
    private final ColorSetting wallFill = this.add(new ColorSetting("WallFill", new Color(0, 255, 255, 128)).injectBoolean(true));
    private final ColorSetting wallBox = this.add(new ColorSetting("WallBox", new Color(0, 225, 255, 255)).injectBoolean(true));
    private final ColorSetting wallFade = this.add(new ColorSetting("WallFade", new Color(0, 255, 255, 64)).injectBoolean(true));
    private final ColorSetting wallSideFill = this.add(new ColorSetting("WallSideFill", new Color(0, 255, 255, 128)).injectBoolean(true));
    private final ColorSetting wallSideBox = this.add(new ColorSetting("WallSideBox", new Color(0, 225, 255, 255)).injectBoolean(true));
    private final ColorSetting wallSideFade = this.add(new ColorSetting("WallSideFade", new Color(0, 255, 255, 64)).injectBoolean(true));
    private final SliderSetting updateDelay = this.add(new SliderSetting("UpdateDelay", 50, 0, 1000));
    private final List<BlockPos> tempNormalList = new ArrayList<BlockPos>();
    private final List<BlockPos> tempBedrockList = new ArrayList<BlockPos>();
    private final List<BlockPos> tempAirList = new ArrayList<BlockPos>();
    private final List<BlockPos> tempWallList = new ArrayList<BlockPos>();
    private final List<BlockPos> tempWallSideList = new ArrayList<BlockPos>();
    private final Timer timer = new Timer();
    /**
     * 上一次扫描时玩家所在的方块坐标。
     *
     * <p>[性能·第 10 轮] 坑是<b>静态地形</b>：站在同一个方块里不动，扫描结果必然一模一样。
     * 原实现每 50ms 都把这个球扫一遍（半径 6 ≈ 900 个位置，每个位置 3 次基岩判定 +
     * isHole 约 6 次方块读取 + isDoubleHole），等于每秒约 20 万次方块读取，纯属白烧。
     * 现在：玩家方块坐标没变就跳过；另有 1 秒兜底重扫（防别人在你旁边挖/放方块）。
     */
    private net.minecraft.util.math.BlockPos lastScanPos;
    /**
     * 兜底重扫间隔（毫秒）。
     *
     * <p><b>已改成 0 = 关闭「静止跳过」</b>：业主反馈「坑透视的渲染被砍得太厉害」，
     * 而静止跳过会让坑框的刷新率从 20Hz 掉到 1Hz（别人在你旁边放/挖方块时最多晚 1 秒才更新）。
     * 现在恢复为**每次到点就重扫**（原始行为）；想把性能优化要回来，把它改回 1000 即可。
     */
    private static final long RESCAN_FALLBACK_MS = 0L;
    private final Timer fallbackTimer = new Timer();
    boolean drawing = false;
    private List<BlockPos> normalList = new ArrayList<BlockPos>();
    private List<BlockPos> bedrockList = new ArrayList<BlockPos>();
    private List<BlockPos> airList = new ArrayList<BlockPos>();
    private List<BlockPos> wallList = new ArrayList<BlockPos>();
    private List<BlockPos> wallSideList = new ArrayList<BlockPos>();

    public HoleESP() {
        super("HoleESP", Module.Category.Render);
        this.setChinese("\u5751\u900f\u89c6");
        INSTANCE = this;
    }

    public void onThread() {
        if (HoleESP.nullCheck() || this.isOff()) {
            return;
        }
        if (!this.drawing && this.timer.passedMs(this.updateDelay.getValue())) {
            // [性能] 静止时跳过重扫：坑不会自己长出来
            if (HoleESP.mc.player != null) {
                net.minecraft.util.math.BlockPos now = HoleESP.mc.player.getBlockPos();
                if (now.equals(this.lastScanPos) && !this.fallbackTimer.passedMs(RESCAN_FALLBACK_MS)) {
                    this.timer.reset();
                    return;
                }
                this.lastScanPos = now;
                this.fallbackTimer.reset();
            }
            this.normalList = new ArrayList<BlockPos>(this.tempNormalList);
            this.bedrockList = new ArrayList<BlockPos>(this.tempBedrockList);
            this.airList = new ArrayList<BlockPos>(this.tempAirList);
            this.wallList = new ArrayList<BlockPos>(this.tempWallList);
            this.wallSideList = new ArrayList<BlockPos>(this.tempWallSideList);
            this.timer.reset();
            this.tempBedrockList.clear();
            this.tempNormalList.clear();
            this.tempAirList.clear();
            this.tempWallList.clear();
            this.tempWallSideList.clear();
            for (BlockPos pos : BlockUtil.getSphere(this.getDistance.getValueFloat(), HoleESP.mc.player.getPos())) {
                Type type;
                if (this.isBedrock(pos) && this.isBedrock(pos.up(2)) && this.isBedrock(pos.down())) {
                    Direction side = this.getWallSide(pos);
                    if (side != null || !this.sideCheck.getValue()) {
                        this.tempWallList.add(pos);
                    }
                    if (side != null) {
                        this.tempWallSideList.add(pos.offset(side));
                    }
                }
                if ((type = this.isHole(pos)) == Type.Bedrock) {
                    this.tempBedrockList.add(pos);
                    continue;
                }
                if (type == Type.Normal) {
                    this.tempNormalList.add(pos);
                    continue;
                }
                if (type != Type.Air) continue;
                this.tempAirList.add(pos);
            }
        }
    }

    private Direction getWallSide(BlockPos pos) {
        double getDistance = Double.MAX_VALUE;
        Direction side = null;
        for (Direction direction : Direction.values()) {
            BlockPos offsetPos;
            if (direction == Direction.UP || direction == Direction.DOWN || !BlockUtil.canCollide(new Box((offsetPos = pos.offset(direction)).down())) || BlockUtil.canCollide(new Box(offsetPos)) || BlockUtil.canCollide(new Box(offsetPos.up()))) continue;
            if (side == null) {
                side = direction;
                getDistance = HoleESP.mc.player.getEyePos().distanceTo(offsetPos.toCenterPos());
                continue;
            }
            if (!(HoleESP.mc.player.getEyePos().distanceTo(offsetPos.toCenterPos()) < getDistance)) continue;
            side = direction;
            getDistance = HoleESP.mc.player.getEyePos().distanceTo(offsetPos.toCenterPos());
        }
        return side;
    }

    private boolean isBedrock(BlockPos pos) {
        return HoleESP.mc.world.getBlockState(pos).getBlock() == Blocks.BEDROCK;
    }

    Type isHole(BlockPos pos) {
        if (HoleESP.mc.world.isAir(pos) && (!this.airYCheck.getValue() || pos.getY() == HoleESP.mc.player.getBlockY() - 1 || pos.getY() == HoleESP.mc.player.getBlockY()) && tcp.HOLE.isHard(pos.up())) {
            return Type.Air;
        }
        int blockProgress = 0;
        boolean bedRock = true;
        for (Direction i : Direction.values()) {
            if (i == Direction.UP || i == Direction.DOWN || !tcp.HOLE.isHard(pos.offset(i))) continue;
            if (HoleESP.mc.world.getBlockState(pos.offset(i)).getBlock() != Blocks.BEDROCK) {
                bedRock = false;
            }
            ++blockProgress;
        }
        if (HoleESP.mc.world.isAir(pos) && HoleESP.mc.world.isAir(pos.up()) && HoleESP.mc.world.isAir(pos.up(2)) && blockProgress > 3 && BlockUtil.canCollide((Entity)HoleESP.mc.player, new Box(pos.down()))) {
            if (bedRock) {
                return Type.Bedrock;
            }
            return Type.Normal;
        }
        if (tcp.HOLE.isDoubleHole(pos)) {
            return Type.Normal;
        }
        return Type.None;
    }

    @Override
    public void onRender3D(MatrixStack matrixStack) {
        this.drawing = true;
        this.draw(matrixStack, this.bedrockList, this.bedrockFill, this.bedrockFade, this.bedrockBox, this.height.getValue());
        this.draw(matrixStack, this.airList, this.airFill, this.airFade, this.airBox, this.airHeight.getValue());
        this.draw(matrixStack, this.normalList, this.normalFill, this.normalFade, this.normalBox, this.height.getValue());
        this.draw(matrixStack, this.wallList, this.wallFill, this.wallFade, this.wallBox, this.wallHeight.getValue());
        this.draw(matrixStack, this.wallSideList, this.wallSideFill, this.wallSideFade, this.wallSideBox, this.height.getValue());
        this.drawing = false;
    }

    private void draw(MatrixStack matrixStack, List<BlockPos> list, ColorSetting fill, ColorSetting fade, ColorSetting box, double height) {
        for (BlockPos pos : list) {
            double getDistance = HoleESP.mc.player.getPos().distanceTo(pos.toCenterPos());
            double alpha = getDistance > this.startFade.getValue() ? Math.max(Math.min(1.0, 1.0 - (getDistance - this.startFade.getValue()) / (this.getDistance.getValue() - this.startFade.getValue())), 0.0) : 1.0;
            Box espBox = new Box((double)pos.getX(), (double)pos.getY(), (double)pos.getZ(), (double)(pos.getX() + 1), (double)pos.getY() + height, (double)(pos.getZ() + 1));
            if (fill.booleanValue) {
                if (fade.booleanValue) {
                    Render3DUtil.drawFadeFill(matrixStack, espBox, ColorUtil.injectAlpha(fill.getValue(), (int)((double)fill.getValue().getAlpha() * alpha)), ColorUtil.injectAlpha(fade.getValue(), (int)((double)fade.getValue().getAlpha() * alpha)));
                } else {
                    Render3DUtil.drawFill(matrixStack, espBox, ColorUtil.injectAlpha(fill.getValue(), (int)((double)fill.getValue().getAlpha() * alpha)));
                }
            }
            if (!box.booleanValue) continue;
            Render3DUtil.drawBox(matrixStack, espBox, ColorUtil.injectAlpha(box.getValue(), (int)((double)box.getValue().getAlpha() * alpha)));
        }
    }

    public static enum Type {
        None,
        Air,
        Normal,
        Bedrock;

    }
}

