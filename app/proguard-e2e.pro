# The tests on emulators call the app's own classes; the libraries are cut as in a release.
-keep class cloud.dopp.homes.** { *; }
-keep class kotlin.** { *; }
