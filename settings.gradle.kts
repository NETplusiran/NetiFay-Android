pluginManagement {
    repositories {
        val localPlugins = file("gradle/netifay-maven")
        if (localPlugins.isDirectory) {
            maven {
                name = "NetiFayLocalAndroidPlugins"
                url = localPlugins.toURI()
                content {
                    includeGroupByRegex("com[.]android([.].*)?")
                    includeGroup("androidx.databinding")
                }
                metadataSources {
                    mavenPom()
                    ignoreGradleMetadataRedirection()
                }
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val localTools = file("gradle/netifay-maven")
        if (localTools.isDirectory) {
            maven {
                url = localTools.toURI()
                content {
                    includeModule("com.android.tools", "desugar_jdk_libs")
                    includeModule("com.android.tools", "desugar_jdk_libs_configuration")
                }
            }
        }
        maven("https://maven.aliyun.com/repository/google/") {
            content {
                includeGroupByRegex("androidx[.].*")
                includeGroupByRegex("com[.]android[.].*")
                includeGroup("com.google.android.material")
            }
        }
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "v2rayNG"
include(":app")
