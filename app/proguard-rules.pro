# Only what nobody calls goes; names stay, so a crash report and the words that name an exception stay readable.
-dontobfuscate

# The network drive (smbj) and its cryptography look classes up by name.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Java parts that are not on Android; the drive's library names them (Kerberos, an expression language) and we never call them.
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
