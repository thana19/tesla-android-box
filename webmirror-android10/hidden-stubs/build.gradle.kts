// Stubs of hidden Android classes. The app uses them with compileOnly, so they are never packaged in the APK.
plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
