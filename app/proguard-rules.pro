# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Mantener la actividad de la alarma para que el sistema la encuentre por nombre
-keep class com.quilterrier.app.ui.screens.AlarmTaskPopupActivity { *; }

# Mantener los modelos de datos y DAOs (necesarios para que la alarma lea la DB en release)
-keep class com.quilterrier.app.data.** { *; }

# Mantener los componentes de notificación
-keep class com.quilterrier.app.notification.** { *; }

# Mantener clases de soporte de AndroidX que manejan notificaciones
-keep class androidx.core.app.NotificationCompat** { *; }