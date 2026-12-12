# Only applied when -Ptextra.minify=true
-keep class com.dhiva404.textra.input.InputService { *; }
-keep class com.dhiva404.textra.input.IInputService { *; }
-keep class com.dhiva404.textra.input.IInputService$Stub { *; }
-keep class rikka.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-keep class com.android.billingclient.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
-dontwarn org.lsposed.hiddenapibypass.**
