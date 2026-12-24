plugins {
    id("bilume.android.feature")
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:data"))
    implementation(project(":core:navigation"))
    implementation(project(":core:common"))
    implementation(project(":core:player"))
    implementation(project(":core:player-media3"))
    implementation(project(":core:danmaku"))
    implementation(project(":core:danmaku-ui"))
    implementation(libs.coil.compose)
}
