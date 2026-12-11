plugins {
    alias(libs.plugins.expirywatch.android.feature)
}

android {
    namespace = "io.github.abhik9.expirywatch.feature.shopping"
}

dependencies {
    implementation(projects.core.scanner)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
