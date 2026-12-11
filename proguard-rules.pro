-repackageclasses 'ts'
-allowaccessmodification
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keep class com.truesafety.app.model.** { *; }
-keepclassmembers class com.truesafety.app.ui.PolicyActivity$TrueSafetyBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.android.billingclient.api.** { *; }
