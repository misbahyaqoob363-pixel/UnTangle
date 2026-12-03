# Add project specific ProGuard rules here.
-keepattributes *Annotation*
-keepclassmembers class * implements kotlinx.serialization.KSerializer { *; }
