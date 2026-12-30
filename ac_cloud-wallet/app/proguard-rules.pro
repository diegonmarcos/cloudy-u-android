# #2489 R8 only removes unused library code (RAM: the dex is what the app holds in memory). Names stay, and so does all fleet code:
# providers, IPC and settings reach it by name.
-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class com.diegonmarcos.** { *; }
# JavaMail / activation load their providers and content handlers by name (META-INF/javamail.*, mailcap).
-keep class com.sun.mail.** { *; }
-keep class javax.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-keep class org.apache.harmony.** { *; }
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.security.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
