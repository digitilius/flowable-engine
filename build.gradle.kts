// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
plugins {
    java
    id("org.springframework.boot") version "4.0.10"
    id("com.diffplug.spotless") version "8.12.0"
}

group = "com.digitilius"
// version comes from gradle.properties

val flowableVersion = providers.gradleProperty("flowableVersion").get()

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))

    // BPMN + DMN + CMMN: REST servlets at /process-api, /dmn-api and /cmmn-api (plus external job REST).
    // Flowable's built-in IDM is not used: the engine does not store users and groups.
    implementation("org.flowable:flowable-spring-boot-starter-process-rest:$flowableVersion") {
        exclude(group = "org.flowable", module = "flowable-idm-rest")
    }
    implementation("org.flowable:flowable-spring-boot-starter-dmn-rest:$flowableVersion")
    implementation("org.flowable:flowable-spring-boot-starter-cmmn-rest:$flowableVersion") {
        exclude(group = "org.flowable", module = "flowable-idm-rest")
    }
    // Required when multiple engines share the process engine: configurator registers DMN/CMMN on startup.
    implementation("org.flowable:flowable-dmn-spring-configurator:$flowableVersion")
    implementation("org.flowable:flowable-cmmn-spring-configurator:$flowableVersion")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-liquibase")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.awaitility:awaitility")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("com.h2database:h2")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
}

tasks.jar {
    enabled = false // only the executable bootJar is built
}

tasks.test {
    useJUnitPlatform()
}

// License headers: check the header only, do not format the code.
val licenseHeader = """
    // Copyright 2026 Stanislav Makarov and contributors
    // SPDX-License-Identifier: Apache-2.0

    """.trimIndent()

spotless {
    // Generic format rather than java {}: java {} does not check package-info.java.
    // package-info.java files are checked by the separate tasks below: the generic license step
    // replaces their leading javadoc.
    format("java") {
        target("src/main/java/**/*.java", "src/test/java/**/*.java")
        targetExclude("**/package-info.java")
        licenseHeader(licenseHeader, "(package|import|public|class|module)")
    }
    kotlinGradle {
        target("*.gradle.kts", "settings.gradle.kts")
        licenseHeader(licenseHeader, "(pluginManagement|plugins|rootProject|dependencyResolutionManagement)")
    }
}

// package-info.java: the header is placed before the package javadoc.
val packageInfoFiles = fileTree("src") { include("**/package-info.java") }
val packageInfoHeader = licenseHeader.trimEnd() + "\n\n"

fun stripPackageInfoHeader(text: String): String {
    var t = text
    for (line in licenseHeader.trimEnd().lines()) {
        if (t.startsWith(line + "\n")) t = t.removePrefix(line + "\n")
    }
    return t.trimStart('\n')
}

val spotlessPackageInfoApply = tasks.register("spotlessPackageInfoApply") {
    description = "Adds the license header to package-info.java"
    val files = packageInfoFiles
    val header = packageInfoHeader
    doLast {
        files.forEach { f ->
            val text = f.readText()
            if (!text.startsWith(header)) f.writeText(header + stripPackageInfoHeader(text))
        }
    }
}

val spotlessPackageInfoCheck = tasks.register("spotlessPackageInfoCheck") {
    description = "Checks the license header in package-info.java"
    val files = packageInfoFiles
    val header = packageInfoHeader
    doLast {
        val bad = files.filter { !it.readText().startsWith(header) }
        if (!bad.isEmpty()) {
            throw GradleException("Missing license header: " + bad.joinToString { it.path } + ". Run ./gradlew spotlessApply")
        }
    }
}

tasks.named("spotlessApply") { dependsOn(spotlessPackageInfoApply) }
tasks.named("spotlessCheck") { dependsOn(spotlessPackageInfoCheck) }
