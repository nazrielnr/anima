# Names stay as they are: a report from somebody's car must be readable, and nothing here is secret.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
# Started by name with app_process, see Butler.
-keep class id.anima.Butler { *; }
-keep class org.maplibre.** { *; }
-keep class com.mapbox.** { *; }
-keep class btools.** { *; }
-dontwarn org.maplibre.**
-dontwarn okhttp3.**
-dontwarn btools.**
