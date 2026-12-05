import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.tuah.accountnest"
    // Koreksi Jimmy 4 Des 10:39: HP Jimmy sudah Android 17 — minSdk 31
    // (Android 12), targetSdk 36, compileSdk 36. Platform android-36
    // sudah ada di SDK sandbox; belum ada android-37, jadi 36 adalah
    // target tertinggi yang bisa diverifikasi di sini (tetap jalan di
    // Android 17 — target 36 < 37 tidak memblokir instalasi di 17).
    compileSdk = 36
    buildToolsVersion = "36.0.0" // SDK sandbox hanya menyediakan 36.0.0

    defaultConfig {
        applicationId = "id.tuah.accountnest"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    // Tanda tangan PERSISTEN (kunci BARU, dibuat 5 Des 2026 untuk
    // AccountNest 1.0 yang bersih dari awal): keystore disimpan di dalam
    // proyek (accountnest.keystore, chmod 600), password di
    // keystore.properties (chmod 600, masuk .gitignore, JANGAN di-commit
    // dan JANGAN ditulis di laporan/chat). Semua build berikutnya pakai
    // kunci yang sama, jadi update langsung (tanpa uninstall) bisa jalan.
    // Catatan kunci dicatat di KEYSTORE-INFO.md (tanpa password).
    // Latar belakang: kunci lama hilang saat sandbox diganti, sehingga
    // build lama sempat memakai kunci berbeda dan tidak bisa update
    // langsung — jangan ulangi: keystore ini harus ikut tersimpan.
    val keystoreProps = Properties()
    val keystorePropsFile = rootProject.file("keystore.properties")
    if (keystorePropsFile.exists()) {
        keystoreProps.load(FileInputStream(keystorePropsFile))
    }
    // CI (GitHub Actions): tanpa keystore.properties + accountnest.keystore,
    // build debug memakai debug keystore bawaan dan release tanpa signing —
    // kunci persisten TIDAK PERNAH masuk repo/CI. Di mesin lokal (file ada),
    // perilaku tidak berubah: tetap kunci persisten.
    val hasPersistentKey = keystorePropsFile.exists()
        && rootProject.file(keystoreProps.getProperty("storeFile", "accountnest.keystore")).exists()
        && keystoreProps.getProperty("storePassword") != null
        && keystoreProps.getProperty("keyPassword") != null
    signingConfigs {
        create("persistent") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile", "accountnest.keystore"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias", "accountnest")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasPersistentKey) signingConfig = signingConfigs.getByName("persistent")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = false
            if (hasPersistentKey) signingConfig = signingConfigs.getByName("persistent")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Lint dimatikan untuk build di sandbox: artefak lint-gradle 31.5.2
    // tidak ada di repo Maven offline. Bukan bagian fitur aplikasi;
    // di mesin dengan internet, hapus blok ini untuk mengaktifkan lint.
    tasks.matching { it.name.startsWith("lint") }.configureEach { enabled = false }
}

dependencies {
    // Artefak lama yang isinya sudah dilebur ke kotlin-stdlib 2.0.21 /
    // lifecycle-common 2.6.2 — tanpa exclude, checkDebugDuplicateClasses
    // gagal karena kelas ganda (jdk7/jdk8 1.6.21, lifecycle-java8 2.2.0).
    configurations.all {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
        exclude(group = "androidx.lifecycle", module = "lifecycle-common-java8")
    }

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Layout responsif/adaptif (semua ukuran layar, tablet 10-14 inch).
    implementation("androidx.constraintlayout:constraintlayout:2.0.1")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.biometric:biometric:1.2.0-alpha05")
}
