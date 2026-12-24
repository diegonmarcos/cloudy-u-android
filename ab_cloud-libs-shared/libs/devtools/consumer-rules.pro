# Consumer ProGuard rules for libs:devtools.
# #2300 screen/ComposeReader reads Compose's semantics by name (devtools does not depend on Compose, and links into apps without it):
# keep those names through R8. In an app without Compose these match nothing.
-keep interface androidx.compose.ui.node.RootForTest { *; }
-keepclassmembers class * implements androidx.compose.ui.node.RootForTest { *** getSemanticsOwner(); }
-keep class androidx.compose.ui.semantics.** { *; }
-keepclassmembers class androidx.compose.ui.geometry.Rect { float getLeft(); float getTop(); float getRight(); float getBottom(); }
-keep class androidx.compose.ui.text.AnnotatedString { <init>(...); public java.lang.String toString(); }
-keepclassmembers enum androidx.compose.ui.state.ToggleableState { *; }
