# 名前を聞く耳（Vosk）は、JNA が名前で探して呼ぶ
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
# JNA はパソコンの画面の部品にも触れるが、Android にはない
-dontwarn java.awt.**
