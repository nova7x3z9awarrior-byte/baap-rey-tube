## Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.aistudio.newtube.**$$serializer { *; }
-keepclassmembers class com.aistudio.newtube.** {
    *** Companion;
}

## Media3
-dontwarn androidx.media3.**
