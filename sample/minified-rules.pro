# The "minified" build type's own rules: none on purpose. Its R8 build must work with only the
# consumer rules the library ships, like an app that shrinks with rules of its own and without
# AGP's proguard-android-optimize.txt. verifyMinifiedBridge checks that the card bridge survives.
