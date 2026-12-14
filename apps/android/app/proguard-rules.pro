# R8 rules for the release build (and the benchmark build made from it).
#
# Room, MapLibre, Compose, navigation3, lifecycle and coroutines all ship consumer rules
# in their AARs, so they need nothing here. The rules below only cover what those miss.

# Keep line numbers so crash traces from a sideloaded build can be retraced with mapping.txt.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
