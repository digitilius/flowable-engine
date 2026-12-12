plugins {
    java
    id("org.springframework.boot") version "4.0.10"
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
