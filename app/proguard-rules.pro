# JNA 的桌面窗口句柄接口只在桌面 JVM 使用。
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window

# ML Kit 启动时按清单中的类名反射调用无参构造方法。
-keepclassmembers class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
