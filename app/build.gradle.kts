plugins {
    id("bilume.android.application")
    alias(libs.plugins.androidx.baselineprofile)
}

androidComponents {
    beforeVariants(selector().withBuildType("dev")) { variant ->
        (variant as com.android.build.api.variant.HasUnitTestBuilder).enableUnitTest = true
    }
}

baselineProfile {
    dexLayoutOptimization = true
    saveInSrc = true
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(project(":core:datastore"))
    implementation(project(":core:database"))
    implementation(project(":core:data"))
    implementation(project(":core:player"))
    implementation(project(":core:player-media3"))
    implementation(project(":core:offline"))
    implementation(libs.media3.exoplayer)
    implementation(project(":core:danmaku"))
    implementation(project(":core:danmaku-ui"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:ui"))
    implementation(project(":core:navigation"))

    implementation(project(":feature:home"))
    implementation(project(":feature:bangumi"))
    implementation(project(":feature:dynamic"))
    implementation(project(":feature:messages"))
    implementation(project(":feature:search"))
    implementation(project(":feature:video"))
    implementation(project(":feature:profile"))
    implementation(project(":feature:login"))
    implementation(project(":feature:settings"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baseline-profile"))
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:${libs.versions.kotlin.get()}")
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
