# R8 rules for the Fils release build (2.9.2). Everything here is something that is found by name at run time.

# PDF statements: PDFBox reads fonts, character maps and other resources by class and file name; BouncyCastle looks up
# its algorithms by class name (password-protected PDFs). Keep both whole.
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.bouncycastle.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.apache.**
-dontwarn javax.**
-dontwarn java.awt.**

# Room, WorkManager, Compose, Biometric and the Android components in the manifest ship their own keep rules.

# Keep readable line numbers in crash reports (the mapping file in the bundle turns them back into real names).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
