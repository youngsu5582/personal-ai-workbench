// 인가 서버 모듈.
//
// 인가 서버 라이브러리는 이 모듈만 본다. 앱의 다른 모듈은 그 클래스를 쓰려 해도 컴파일되지 않는다.
// 실행 가능한 jar 는 만들지 않는다. 앱이 이 모듈을 가져가 한 프로세스로 뜬다.
plugins {
	kotlin("jvm")
	kotlin("plugin.spring")
	id("io.spring.dependency-management")
}

group = "dev.joyson"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

repositories {
	mavenCentral()
}

dependencyManagement {
	imports {
		// Boot 플러그인을 적용하지 않으므로 버전 관리를 직접 건다. 앱과 같은 Boot 버전을 따른다.
		mavenBom(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES)
	}
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-security-oauth2-authorization-server")
	// 발급한 인가를 DB 에 둔다.
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	// 라이브러리 클래스를 직접 쓰는 테스트는 이 모듈에만 둘 수 있다. 앱 모듈의 테스트는 그 클래스를 보지 못한다.
	testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
}

tasks.test {
	useJUnitPlatform()
	// 앱 모듈의 클래스를 고른 `--tests` 필터가 이 모듈에서 아무것도 못 찾아도 빌드를 깨지 않는다.
	filter { isFailOnNoMatchingTests = false }
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
	}
}
