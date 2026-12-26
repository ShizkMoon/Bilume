plugins {
    id("bilume.android.library")
}

dependencies {
    implementation(project(":core:model"))
    api(project(":core:common"))
    api(project(":core:network"))
    api(project(":core:datastore"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.okhttp)
    testImplementation(libs.ktor.client.mock)
}
