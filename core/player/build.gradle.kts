plugins {
    id("bilume.jvm.library")
}

dependencies {
    implementation(project(":core:model"))
    api(project(":core:common"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}
