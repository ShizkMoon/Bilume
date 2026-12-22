plugins {
    id("bilume.jvm.library")
}

dependencies {
    implementation(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
}
