# F:/TCPHack/tools/obf-test/rules.pro
# 与 F:/TCPHack/proguard-rules.pro 同构的最小规则集。
# 路径（-injars / -outjars / -libraryjars / -printmapping）由 run.ps1 在执行期拼进来，
# 这样 A/B 两组只差"有没有把库 jar 挂进 -libraryjars"这一个变量。

-dontshrink
-dontoptimize
-dontusemixedcaseclassnames
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,Deprecated,LineNumberTable,SourceFile

# 入口点：类名是字符串，改名就加载不到
-keep class demo.mod.Main { *; }

# Mixin：类名写在 json 字符串里
-keep class demo.mod.MixinLike { *; }

# 枚举常量名：配置按 Enum.name() 存取
-keepclassmembers enum demo.mod.** { *; }

# ⚠️ 这里**故意不写** @Tick 处理函数的 keep 规则。
#   TCPHack 实际保留了它们（双保险），本测试台特意去掉，用来验证
#   "注解驱动的反射分发其实不依赖方法名"这个更强的结论。
# -keepclassmembers class demo.mod.** { @demo.mod.Tick <methods>; }

-dontwarn demo.**
