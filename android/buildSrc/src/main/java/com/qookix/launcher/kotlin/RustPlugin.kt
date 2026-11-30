import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.kotlin.dsl.configure

const val TASK_GROUP = "rust"

/** universal 变体打进的全部 ABI；顺序与 [DEFAULT_ARCH_LIST] 同下标对齐。 */
private val DEFAULT_ABI_LIST = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

/** 每个 ABI 一个 Gradle flavor（也是 `assemble<Arch><BuildType>` 名字的中间段）。 */
private val DEFAULT_ARCH_LIST = listOf("arm64", "arm", "x86", "x86_64")

/** Rust target 短名，与 [DEFAULT_ARCH_LIST] 同下标配对。 */
private val DEFAULT_TARGET_LIST = listOf("aarch64", "armv7", "i686", "x86_64")

/**
 * 读 `-Pxxx=a,b,c` 形式的逗号分隔属性。
 *
 * 原来直接 `split(',')`：写成 `-PabiList=arm64-v8a, x86_64` 时第二项带前导空格，
 * abiFilters 里就多出一个永远匹配不上的 `" x86_64"`（静默少编一个 ABI）；
 * archList 被污染时任务名会变成 `" x86_64Debug"`，下游 `tasks[...]` 直接抛
 * UnknownTaskException。空值 `-PabiList=` 也会得到 `[""]`。统一 trim + 丢空项。
 */
private fun Project.csvProperty(name: String, default: List<String>): List<String> =
    (findProperty(name) as? String)
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.takeIf { it.isNotEmpty() }
        ?: default

open class Config {
    lateinit var rootDirRel: String
}

open class RustPlugin : Plugin<Project> {
    private lateinit var config: Config

    override fun apply(project: Project) = with(project) {
        config = extensions.create("rust", Config::class.java)

        val abiList = csvProperty("abiList", DEFAULT_ABI_LIST)
        val archList = csvProperty("archList", DEFAULT_ARCH_LIST)
        val targetsList = csvProperty("targetList", DEFAULT_TARGET_LIST)

        // rust target 与 flavor 名按「同下标」配对：两个列表长度不等时原来会在
        // archList[index] 抛 IndexOutOfBoundsException（配置阶段直接崩，且看不出原因）。
        if (archList.size != targetsList.size) {
            throw GradleException(
                "rust 插件：archList(${archList.size} 项: ${archList.joinToString(",")}) 与 " +
                    "targetList(${targetsList.size} 项: ${targetsList.joinToString(",")}) 必须一一对应"
            )
        }

        extensions.configure<ApplicationExtension> {
            @Suppress("UnstableApiUsage")
            flavorDimensions.add("abi")
            productFlavors {
                create("universal") {
                    dimension = "abi"
                    ndk {
                        abiFilters += abiList
                    }
                }
                DEFAULT_ARCH_LIST.forEachIndexed { index, arch ->
                    create(arch) {
                        dimension = "abi"
                        ndk {
                            abiFilters.add(DEFAULT_ABI_LIST[index])
                        }
                    }
                }
            }
        }

        afterEvaluate {
            /** `merge<Variant>JniLibFolders`；缺失时给可定位的报错，而不是裸 UnknownTaskException。 */
            fun mergeJniLibFolders(variant: String): Task {
                val taskName = "merge${variant}JniLibFolders"
                return tasks.findByName(taskName) ?: throw GradleException(
                    "rust 插件：找不到 $taskName。ABI flavor 只有 " +
                        ((listOf("universal") + DEFAULT_ARCH_LIST).joinToString(",")) +
                        "，请检查 -ParchList（当前：${archList.joinToString(",")}）"
                )
            }

            for (profile in listOf("debug", "release")) {
                val profileCapitalized = profile.replaceFirstChar { it.uppercase() }
                val buildTask = tasks.maybeCreate(
                    "rustBuildUniversal$profileCapitalized",
                    DefaultTask::class.java
                ).apply {
                    group = TASK_GROUP
                    description = "Build dynamic library in $profile mode for all targets"
                }

                mergeJniLibFolders("Universal$profileCapitalized").dependsOn(buildTask)

                for ((targetName, targetArch) in targetsList.zip(archList)) {
                    val targetArchCapitalized = targetArch.replaceFirstChar { it.uppercase() }
                    val targetBuildTask = tasks.maybeCreate(
                        "rustBuild$targetArchCapitalized$profileCapitalized",
                        BuildTask::class.java
                    ).apply {
                        group = TASK_GROUP
                        description = "Build dynamic library in $profile mode for $targetArch"
                        rootDirRel = config.rootDirRel
                        target = targetName
                        release = profile == "release"
                    }

                    buildTask.dependsOn(targetBuildTask)
                    mergeJniLibFolders("$targetArchCapitalized$profileCapitalized")
                        .dependsOn(targetBuildTask)
                }
            }
        }
    }
}
