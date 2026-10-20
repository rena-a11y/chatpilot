# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.pandr.chatpilot.data.**$$serializer { *; }
-keepclassmembers class com.pandr.chatpilot.data.** { *** Companion; }
