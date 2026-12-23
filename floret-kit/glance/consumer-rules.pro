# Glance maps each widget to its receivers by the provider's class name. R8's
# class merging folded GlanceAppWidget subclasses into one class, so they all
# shared a name and redrew each other's slots (agendula#92).
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }

# Glance instantiates ActionCallbacks reflectively through a no-arg constructor.
# Its own consumer rule keeps the class but not that constructor, so R8 pruned it
# and every action callback failed with NoSuchMethodException (agendula#75).
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
