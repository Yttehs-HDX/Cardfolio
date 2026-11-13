# Release builds run R8 in full mode and shrink resources. Room, Gson, Compose, Coil and
# OkHttp ship the consumer rules their reflection needs (Room keeps the generated
# WalletDatabase_Impl); Cardfolio itself has no reflective models to preserve.
#
# Keep file and line information so release stack traces retain source positions, and hide
# the original file names. CI uploads mapping.txt next to each release build; retrace it to
# recover the original symbols and lines.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
