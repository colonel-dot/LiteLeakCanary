plugins {
    id("java-library")
    kotlin("jvm")
    id("com.android.lint")
}

dependencies {
    compileOnly("com.android.tools.lint:lint-api:31.4.0")
    compileOnly("com.android.tools.lint:lint-checks:31.4.0")
}