# ML Kit finds its components by reflection, through each registrar's no-argument constructor.
# R8's full mode strips those constructors, and then the segmenter never starts.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
