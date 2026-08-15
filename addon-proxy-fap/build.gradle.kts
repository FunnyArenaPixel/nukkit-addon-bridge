plugins {
    `java-library`
    // gradleup shadow 8.3.x：ASM 支持 Java 21 字节码（旧 8.1.1 无法 relocate Java 21 class）
    id("com.gradleup.shadow") version "8.3.6"
}

dependencies {
    implementation(project(":addon-bridge-core"))
    implementation(project(":addon-pack-tools"))
    implementation(project(":bridge-protocol"))
    // WDPE NetEase 分支 API（repo.mot.dev）
    compileOnly("dev.waterdog.waterdogpe:waterdog-netease:2.0.4-SNAPSHOT")
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveBaseName.set("addon-proxy-fap")
    archiveClassifier.set("")
    archiveVersion.set("")
    // Jackson 打包进插件（WDPE 自带 Gson，不含 Jackson）
    mergeServiceFiles()
    // 关键：重定位 Jackson，避免与 WDPE 主程序自带的旧版 Jackson
    // （nimbus-jose-jwt 传递依赖）冲突。插件类加载器是 parent-first，
    // 不重定位会加载 WDPE 的旧 Jackson，导致 record @JsonValue 序列化失败。
    relocate("com.fasterxml.jackson", "net.easecation.bridge.libs.jackson")
    // 排除 jackson multi-release jar 的版本化条目（JVM 不会在插件类加载器中启用 MRT，
    // 这些未重定位的 com/fasterxml/jackson 残留类会污染类路径判断）
    exclude("META-INF/versions/**")
}

tasks.named("build") {
    dependsOn(tasks.named("shadowJar"))
}
