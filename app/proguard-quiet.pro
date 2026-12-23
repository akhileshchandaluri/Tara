# What she heard and saw helps while testing. The finished app writes none of it into the phone's log.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
