# Libraries used here (Hilt, Room, kotlinx.serialization, Retrofit, OkHttp, Coil, CameraX, ML Kit,
# ZXing, Glance) ship their own consumer R8 rules, so few extra keep rules are needed.

# ML Kit finds its components by the class names in manifest metadata and creates them by
# reflection. In full mode, R8 drops the constructor of a class kept without members, which left
# the barcode scanner without its component in 1.1.0. CI checks that these stay intact.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

# Glance creates the widget's button callbacks by class name, so their constructors must stay.
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    <init>();
}

# Guava uses this CLASS-retained field marker for Objective-C translation only.
# Android never reads it. Keep missing-class checks enabled for all other types.
-dontwarn com.google.j2objc.annotations.RetainedWith

# Repackage into a single package to shrink the APK a little more.
-repackageclasses
