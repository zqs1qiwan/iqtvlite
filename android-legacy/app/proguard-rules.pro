-keep class tv.iqtvlite.legacy.** { *; }
-keep class fi.iki.elonen.** { *; }
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn okio.**
-dontwarn okhttp3.**
# Conscrypt's Android 4.x socket adapters reference framework classes absent from android.jar.
-dontwarn com.android.org.conscrypt.SSLParametersImpl
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
