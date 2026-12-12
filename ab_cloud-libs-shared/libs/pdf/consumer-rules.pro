# #1949 the pdfium binding reaches its JNI half by name: R8 in a minifying consumer (Cloud Notes, Cloud Camera) must not rename it.
-keep class io.legere.pdfiumandroid.** { *; }
-dontwarn io.legere.pdfiumandroid.**

# #2059 digital-ID signing: BouncyCastle's provider loads its algorithm classes by name (org.bouncycastle.jcajce.provider.*), so a minifying
# consumer (Cloud Notes, Cloud Camera) must keep them or the PKCS#12 load and the CMS signature fail at run time only.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
