# Gson читает эти классы через рефлексию — R8 не должен их переименовывать/выкидывать
-keep class com.personal.flacdriveplayer.DriveSource { *; }
-keep class com.personal.flacdriveplayer.DriveFolder { *; }
-keep class com.personal.flacdriveplayer.DriveTrack { *; }
-keep class com.personal.flacdriveplayer.FoldersResponse { *; }
-keep class com.personal.flacdriveplayer.FilesResponse { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepattributes Signature, *Annotation*
# Gson 2.10.1 ссылается на sun.misc.Unsafe, которого нет на Android
-dontwarn sun.misc.**

# Reader.read вызывается из нативного кода через JNI (GetMethodID)
-keep interface com.personal.flacdriveplayer.WavpackNative$Reader { *; }
