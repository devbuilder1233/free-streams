# CloudStream extensions are loaded dynamically at runtime; keep public API members intact.
-keep class com.lagradost.** { *; }
-keep class com.lagradost.cloudstream3.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
-dontwarn com.lagradost.**
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
