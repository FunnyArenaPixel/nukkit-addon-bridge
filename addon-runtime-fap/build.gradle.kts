plugins {
    `java-library`
    // gradleup shadow 8.3.x：ASM 支持 Java 21 字节码（旧 8.1.1 无法 relocate Java 21 class）
    id("com.gradleup.shadow") version "8.3.6"
}

dependencies {
    implementation(project(":addon-bridge-core"))
    implementation(project(":bridge-protocol"))
    implementation(project(":adapter-mot"))
    compileOnly("cn.nukkit:Nukkit:MOT-SNAPSHOT")
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveBaseName.set("addon-runtime-fap")
    archiveClassifier.set("")
    archiveVersion.set("")
    // 关键：重定位 Jackson。Nukkit-MOT 主程序自带旧版 jackson-annotations，
    // 插件类加载器 parent-first 会混配旧 annotations + 新 databind，
    // 导致 NoSuchMethodError: JsonProperty.isRequired()。relocate 彻底隔离。
    relocate("com.fasterxml.jackson", "net.easecation.bridge.libs.jackson")
    exclude("META-INF/versions/**")
}

tasks.named("build") {
    dependsOn(tasks.named("shadowJar"))
}
