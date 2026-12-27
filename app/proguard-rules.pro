# Add project specific ProGuard rules here.
# LiteRT-LM native bridge keep rule
-keep class com.google.ai.edge.litertlm.* { *; }

# Keep exception stack line info for diagnostic benchmark reports
-keepattributes SourceFile,LineNumberTable
