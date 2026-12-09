# App-specific R8 keep rules.

# ZXing barcode scanner & encoder
-keep class com.journeyapps.barcodescanner.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Prevent stripping of JNI native bridge if compiled later
-keepclasseswithmembernames class com.dsalmun.luxalarm.NativeCore {
    native <methods>;
}
