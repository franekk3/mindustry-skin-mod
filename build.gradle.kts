plugins {
    java
}

dependencies {
    compileOnly(fileTree("libs") { include("*.jar") })
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.jar {
    archiveBaseName.set("PlayerSkinMod")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}