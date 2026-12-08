# FloatControl R8 rules
# Keep only component entry points required by AndroidManifest / XML if not automatically kept by AAPT2.
# Android Gradle Plugin + AAPT2 automatically generates keep rules for manifest components.
# Keep line numbers for clean crash diagnostics without disabling optimization or shrinking.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
