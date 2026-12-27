plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.serialization") version "2.3.21"
    application
}

group = "app.illuc"
val productVersion = file("../VERSION")
version = productVersion.readText().trim()

tasks.processResources {
    from(productVersion) { rename { "illuc-version.txt" } }
}

val ktorVersion = "3.6.3"
val flywayVersion = "13.15.0"
val testcontainersVersion = "2.0.5"
val junitVersion = "5.14.5"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

application {
    applicationName = "illuc"
    mainClass.set("app.illuc.backend.ApplicationKt")
}

dependencies {
    implementation("io.ktor:ktor-server-core-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-netty-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-status-pages-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-call-logging-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-default-headers-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-forwarded-header-jvm:$ktorVersion")
    implementation("io.ktor:ktor-server-auto-head-response-jvm:$ktorVersion")

    implementation("org.postgresql:postgresql:42.7.15")
    implementation("com.zaxxer:HikariCP:7.1.0")
    implementation("org.flywaydb:flyway-core:$flywayVersion")
    implementation("org.flywaydb:flyway-database-postgresql:$flywayVersion")

    implementation("ch.qos.logback:logback-classic:1.6.10")

    testImplementation("io.ktor:ktor-server-test-host-jvm:$ktorVersion")
    testImplementation("io.ktor:ktor-client-content-negotiation-jvm:$ktorVersion")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.junit.jupiter:junit-jupiter:$junitVersion")
    testImplementation("org.testcontainers:testcontainers:$testcontainersVersion")
    testImplementation("org.testcontainers:testcontainers-postgresql:$testcontainersVersion")
    testImplementation("io.swagger.parser.v3:swagger-parser:2.1.39")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}

val ktlint = configurations.create("ktlint")

dependencies {
    ktlint("com.pinterest.ktlint:ktlint-cli:1.8.0")
}

fun registerKtlint(name: String, format: Boolean) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = if (format) "Format Kotlin sources and tests." else "Lint Kotlin sources and tests."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    if (format) args("--format")
    args("src/**/*.kt")
}

val ktlintCheck = registerKtlint("ktlintCheck", format = false)
registerKtlint("ktlintFormat", format = true)
tasks.check { dependsOn(ktlintCheck) }
