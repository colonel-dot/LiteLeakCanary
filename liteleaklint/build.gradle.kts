plugins {
    id("java-library")
    kotlin("jvm")
    id("com.android.lint")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    compileOnly("com.android.tools.lint:lint-api:31.10.0")
    compileOnly("com.android.tools.lint:lint-checks:31.10.0")

    // Lint 检测器单元测试框架 — lint-tests 自带 lint-api 传递依赖
    testImplementation("com.android.tools.lint:lint-tests:31.10.0")
    testImplementation("com.android.tools.lint:lint-api:31.10.0")
    testImplementation("com.android.tools.lint:lint-checks:31.10.0")
    testImplementation("junit:junit:4.13.2")
}

// 让依赖此模块的项目自动启用 Lint 规则（关键配置）
lint {
    lintConfig = file("lint.xml")
}
