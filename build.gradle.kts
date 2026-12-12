// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
plugins {
    java
    id("org.springframework.boot") version "4.0.10"
    id("com.diffplug.spotless") version "8.12.0"
}

group = "com.digitilius"
// version берётся из gradle.properties

val flowableVersion = providers.gradleProperty("flowableVersion").get()

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))

    // Только BPMN-движок: process-rest тянет flowable-rest (process REST + external job REST).
    // Встроенный IDM Flowable не используем: пользователей и группы движок не хранит.
    implementation("org.flowable:flowable-spring-boot-starter-process-rest:$flowableVersion") {
        exclude(group = "org.flowable", module = "flowable-idm-rest")
    }
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("com.h2database:h2")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
}

tasks.jar {
    enabled = false // собираем только исполняемый bootJar
}

tasks.test {
    useJUnitPlatform()
}

// Заголовки лицензии: только проверка заголовка, код не форматируем.
val licenseHeader = """
    // Copyright 2026 Stanislav Makarov and contributors
    // SPDX-License-Identifier: Apache-2.0

    """.trimIndent()

spotless {
    // Общий формат, а не java {}: java {} не проверяет package-info.java.
    // Файлы package-info.java проверяют отдельные задачи ниже: общий шаг лицензии
    // заменяет их ведущий javadoc.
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

// package-info.java: заголовок ставится перед javadoc пакета.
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
    description = "Ставит заголовок лицензии в package-info.java"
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
    description = "Проверяет заголовок лицензии в package-info.java"
    val files = packageInfoFiles
    val header = packageInfoHeader
    doLast {
        val bad = files.filter { !it.readText().startsWith(header) }
        if (!bad.isEmpty()) {
            throw GradleException("Нет заголовка лицензии: " + bad.joinToString { it.path } + ". Запустите ./gradlew spotlessApply")
        }
    }
}

tasks.named("spotlessApply") { dependsOn(spotlessPackageInfoApply) }
tasks.named("spotlessCheck") { dependsOn(spotlessPackageInfoCheck) }
