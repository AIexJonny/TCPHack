// F:/TCPHack/tools/tests/breaker/BreakerCallsiteRegression.java
import harness.*;
import net.minecraft.block.*;
import net.minecraft.util.math.*;
import net.minecraft.entity.player.PlayerEntity;
import team.tcp.mod.modules.Module;
import team.tcp.mod.modules.impl.combat.Breaker;
import team.tcp.mod.modules.impl.player.PacketMine;
import team.tcp.api.utils.combat.CombatUtil;
import team.tcp.api.utils.world.BlockUtil;
import team.tcp.mod.modules.settings.impl.*;
import java.lang.reflect.*;

/** 调用真实生产 Breaker；桩只替代游戏世界、方块形状、实体与设置，不模拟网络和严格点击算法。 */
public class BreakerCallsiteRegression {
 static int tests; static Breaker breaker;
 static PlayerEntity player(double x,double y,double z){return new PlayerEntity(new Box(x-.3,y,z-.3,x+.3,y+1.8,z+.3));}
 static void reset(double x,double y,double z)throws Exception{Module.mc=new Client();Module.mc.player=player(-2,64,.5);CombatUtil.target=player(x,y,z);PacketMine.current=null;PacketMine.secondPos=null;PacketMine.mined=null;BlockUtil.strictDenied.clear();breaker=new Breaker();breaker.range.v=20;flag("head",false);flag("face",false);flag("surround",false);}
 static void flag(String name,boolean v)throws Exception{Field f=Breaker.class.getDeclaredField(name);f.setAccessible(true);((BooleanSetting)f.get(breaker)).v=v;}
 static void run(){breaker.onUpdate(new team.tcp.api.events.impl.UpdateEvent());}
 static void check(boolean v,String label){tests++;if(!v)throw new AssertionError(label+" mined="+PacketMine.mined);System.out.println("PASS "+label);}
 static void put(int x,int y,int z,Block b){Module.mc.world.put(x,y,z,b);}
 static void room(int width,int depth){for(int x=-1;x<=width;x++)for(int z=-1;z<=depth;z++){put(x,63,z,Blocks.OBSIDIAN);if(x<0||x>=width||z<0||z>=depth)put(x,64,z,Blocks.OBSIDIAN);}}
 public static void main(String[] args)throws Exception{
  reset(.5,64,.5);put(0,64,0,Blocks.OBSIDIAN);put(0,66,0,Blocks.OBSIDIAN);flag("head",true);run();check(new BlockPos(0,64,0).equals(PacketMine.mined),"burrow precedes head");
  reset(.5,64.995,.5);put(0,64,0,Blocks.OBSIDIAN);run();check(new BlockPos(0,64,0).equals(PacketMine.mined),"feet Y 64.995 keeps layer 64");
  reset(1.27,64,.5);put(0,64,0,Blocks.ENDER_CHEST);run();check(PacketMine.mined==null,"partial collision shape grazing is not burrow");
  reset(1.22,64,.5);put(0,64,0,Blocks.ENDER_CHEST);run();check(new BlockPos(0,64,0).equals(PacketMine.mined),"partial collision positive overlap is burrow");
  reset(.5,64,.5);room(2,2);for(int x=0;x<2;x++)for(int z=0;z<2;z++)put(x,65,z,Blocks.OBSIDIAN);flag("surround",true);BlockPos remote=new BlockPos(2,64,1);BlockUtil.strictDenied.addAll(Module.mc.world.blocks.keySet());BlockUtil.strictDenied.remove(remote);run();check(remote.equals(PacketMine.mined),"2x2 head trap still discovers remote outer wall");
  reset(.5,64,.5);Module.mc.player=player(-3,64,.5);room(3,1);put(3,64,0,Blocks.AIR);flag("surround",true);breaker.range.v=3;BlockPos near=new BlockPos(-1,64,0);BlockUtil.strictDenied.addAll(Module.mc.world.blocks.keySet());BlockUtil.strictDenied.remove(near);run();check(near.equals(PacketMine.mined),"Normal distant opening outside range does not stop near wall");
  reset(.5,64,.5);put(0,64,0,Blocks.BEDROCK);flag("limitless",true);run();check(PacketMine.mined==null,"unbreakable hardness filtered");
  reset(.5,64,.5);put(0,64,0,Blocks.OBSIDIAN);BlockUtil.strictDenied.add(new BlockPos(0,64,0));flag("lenientClick",true);run();check(PacketMine.mined==null,"LenientClick does not loosen body clicks");
  reset(.5,64,.5);room(1,1);flag("surround",true);flag("lenientClick",true);BlockUtil.strictDenied.addAll(Module.mc.world.blocks.keySet());run();check(PacketMine.mined!=null,"LenientClick loosens outer wall clicks");
  reset(3.5,64,.5);Module.mc.player=player(1,64,.5);put(2,64,0,Blocks.OBSIDIAN);flag("surround",true);flag("burrow",false);run();check(PacketMine.mined==null,"self straddle perimeter protected");
  flag("ignoreSelfSurround",true);run();check(new BlockPos(2,64,0).equals(PacketMine.mined),"existing IgnoreSelfBlock true permits protected outer block");
  reset(.5,64,.5);put(0,64,0,Blocks.OBSIDIAN);put(0,66,0,Blocks.OBSIDIAN);flag("head",true);PacketMine.current=new BlockPos(0,66,0);run();check(new BlockPos(0,64,0).equals(PacketMine.mined),"burrow preempts sticky lower-priority head");
  reset(.5,64,.5);put(0,64,0,Blocks.OBSIDIAN);PacketMine.current=new BlockPos(0,64,0);run();check(PacketMine.mined==null,"current valid body candidate preserves mining progress");
  reset(.5,64,.5);put(0,64,0,Blocks.OBSIDIAN);put(9,64,0,Blocks.OBSIDIAN);PacketMine.current=new BlockPos(8,64,0);PacketMine.secondPos=new BlockPos(9,64,0);flag("forceDouble",true);run();check(PacketMine.mined==null,"ForceDouble keeps existing active pair even over burrow");
  System.out.println("PASS Breaker callsite tests="+tests);
 }
}
