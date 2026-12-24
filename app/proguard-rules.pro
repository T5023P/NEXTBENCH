-keepattributes Signature,*Annotation*

# Firestore creates model objects and assigns their fields through reflection.
-keepclassmembers class com.nextbench.data.model.** {
    <fields>;
    <init>(...);
}

# Firestore discovers Kotlin properties from public getters before it writes the
# private backing fields. Keep these names for toObject, including nested values.
-keep class com.nextbench.data.model.UserData,com.nextbench.data.model.ChatPrivacy,com.nextbench.data.model.School {
    public *** get*();
    public boolean is*();
}
