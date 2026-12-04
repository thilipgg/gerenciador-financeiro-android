# Keep Kotlinx Serialization classes and Supabase models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class br.com.fsltda.financeiro.**$$serializer { *; }
-keepclassmembers class br.com.fsltda.financeiro.** {
    *** Companion;
}
-keepclasseswithmembers class br.com.fsltda.financeiro.** {
    kotlinx.serialization.KSerializer serializer(...);
}
