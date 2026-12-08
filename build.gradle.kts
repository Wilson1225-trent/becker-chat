// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
    alias(libs.plugins.kotlinAndroid) apply false
}