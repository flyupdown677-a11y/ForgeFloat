# ForgeFloat ProGuard / R8 keep rules
-keepattributes *Annotation*, Signature
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep class com.forgefloat.core.data.db.** { *; }
-keep class com.forgefloat.core.agent.SubAgentReport { *; }
-keep class com.forgefloat.core.gemini.** { *; }
