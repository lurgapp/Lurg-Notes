# The APK verifier parses signing certificates and PKCS#7 using reflection.
-keepattributes RuntimeVisibleAnnotations
-keep class com.android.apksig.** { *; }

# Document import: POI and PDFBox use reflection and bundled resources.
-keep class org.apache.poi.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.logging.log4j.** { *; }
-dontwarn org.apache.poi.**
-dontwarn com.tom_roush.pdfbox.**

# Firebase Messaging service is declared in AndroidManifest.xml.
-keep class pro.lurg.notes.push.LurgNotesMessagingService { *; }
