# Regole R8 / ProGuard per NamaStefano (com.namastefano.app)
# L'app non utilizza librerie esterne né reflection runtime su modelli JSON.

# Conserva informazioni minime di riga per stack trace diagnostici leggibili in caso di crash
-keepattributes SourceFile,LineNumberTable

# Rimuove eventuali chiamate residue a android.util.Log.d/v/i in Release
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
