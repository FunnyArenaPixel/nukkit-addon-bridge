plugins { `java-library` }

dependencies {
    api(project(":addon-bridge-core"))
    // Nukkit-MOT 官方依赖（来自 https://repo.lanink.cn）
    compileOnly("cn.nukkit:Nukkit:MOT-SNAPSHOT")

    // ByteBuddy for runtime class generation (支持无限数量的自定义物品和实体)
    // 1.17.5：修复 Java 21 上 JdkClassWriter 探测失败（"Could not invoke proxy"）的已知 bug
    implementation("net.bytebuddy:byte-buddy:1.17.5")
}
