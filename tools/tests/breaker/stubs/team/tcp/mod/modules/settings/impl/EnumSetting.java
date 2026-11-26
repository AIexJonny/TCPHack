// F:/TCPHack/tools/tests/breaker/stubs/team/tcp/mod/modules/settings/impl/EnumSetting.java
package team.tcp.mod.modules.settings.impl;import java.util.function.*;public class EnumSetting<T>{public T v;public EnumSetting(String n,T v,Supplier<Boolean> s){this.v=v;}public T getValue(){return v;}public boolean is(T x){return v==x;}}
