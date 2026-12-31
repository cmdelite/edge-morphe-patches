# R8 rules shared by all extensions (applied in settings.gradle.kts).

-dontobfuscate
-dontoptimize

# Extension classes and their members are only referenced by bytecode that patches inject, so R8
# sees no uses of them and would otherwise remove them. Keep the project's extension namespace;
# library classes reached from it (for example kotlin-stdlib) are still shrunk to what the
# extension actually uses. New extension code must stay under app.edge.**.
-keep class app.edge.** {
    *;
}

# Keep line numbers and source file names for readable stack traces from injected extension code.
# Other attributes (annotations, signatures, inner-class metadata) are not needed at runtime and
# only add DEX size for classes that are never renamed.
-keepattributes LineNumberTable,SourceFile
