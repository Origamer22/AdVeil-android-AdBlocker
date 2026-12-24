# Preserve readable stack traces in release builds
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep AdVeilAccessibilityService and all framework lifecycle callbacks
-keep public class com.adveil.app.service.AdVeilAccessibilityService extends android.accessibilityservice.AccessibilityService {
    public <init>();
    protected void onServiceConnected();
    public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent);
    public void onInterrupt();
    public boolean onUnbind(android.content.Intent);
    public void onDestroy();
}

# Keep all Activities and exact class names
# CRITICAL: AdSignatureDatabase matches SimulatedAdPlayerActivity and SimulatedAdActivity FQCNs at runtime
-keep public class com.adveil.app.ui.*Activity extends android.app.Activity {
    *;
}
-keep public class com.adveil.app.ui.SimulatedAdPlayerActivity {
    *;
}
-keep public class com.adveil.app.ui.SimulatedAdActivity {
    *;
}

# Keep all enums in com.adveil.app.** (preserves exact enum names, constants, values(), valueOf(), Kotlin 2.0 getEntries())
-keep enum com.adveil.app.** {
    *;
}

# Keep ViewBinding generated classes
-keep class com.adveil.app.databinding.** {
    *;
}

# Keep custom View constructors referenced via XML inflation
-keepclassmembers class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
