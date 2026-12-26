plugins {
    java
    application
    `java-gradle-plugin`
    `maven-publish`
    id("com.gradle.plugin-publish") version "2.0.0"
}

group = "com.author.example_mod.eternal"
version = "0.0.1"

repositories {
    mavenCentral()
}

dependencies {
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("org.ow2.asm:asm:9.6")
    implementation("org.ow2.asm:asm-util:9.6")
    implementation("org.ow2.asm:asm-tree:9.6")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.apache.commons:commons-lang3:3.14.0")
    implementation("com.sparkjava:spark-core:2.9.4")
    implementation(gradleApi())
}

application {
    mainClass.set("com.author.example_mod.eternal.WebServer")
}

tasks.register<JavaExec>("runWebServer") {
    group = "application"
    description = "Run the web server"

    classpath = files("build/classes/java/main")
    classpath += files("build/resources/main")
    classpath += configurations.compileClasspath.get()

    mainClass.set("com.author.example_mod.eternal.WebServer")

    dependsOn("build")
}

tasks.register<JavaExec>("runN2Tests") {
    group = "verification"
    description = "Run the built-in N2 encode/decode/round-trip tests"

    classpath = files("build/classes/java/main")
    classpath += files("build/resources/main")
    classpath += configurations.compileClasspath.get()

    mainClass.set("com.author.example_mod.eternal.storageFormats.N2\$Tests")

    dependsOn("classes")
}
