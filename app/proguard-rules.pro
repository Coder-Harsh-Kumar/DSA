# Enum names are saved in settings and in the Bin index, so keep them stable across updates.
-keep enum com.spacebachao.app.** { *; }

# Media3 and Play Billing ship their own consumer rules.
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

# ----- Harder to read and modify -----
# Put every class in one flat, meaningless package and drop source file names and line numbers.
-repackageclasses 'o'
-allowaccessmodification
-renamesourcefileattribute ''
# Strip log calls so they can't be used as landmarks.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

# ----- LiteRT (AI Enhance) -----
# The native code finds these classes and methods by name, so they keep their names.
-keep class org.tensorflow.lite.** { *; }
-keep interface org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**
