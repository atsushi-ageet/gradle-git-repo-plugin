package com.layer.gradle.gitrepo

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.treewalk.TreeWalk
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PublishReleasedVersionTest {
    @TempDir
    lateinit var tempDir: File

    private val remoteDir get() = File(tempDir, "remote.git")
    private val projectDir get() = File(tempDir, "project")
    private val cloneDir get() = File(tempDir, "home/maven-test/maven-test")

    @Test
    fun `publishAndPush fails before publishing when the release version exists`() {
        val pom = "releases/com/example/lib/1.0/lib-1.0.pom"
        val seedCommit = seedRemote(pom)
        writeProject(version = "1.0")

        val result = runner("publishAndPush").buildAndFail()

        assertTrue(result.output.contains("Cannot publish versions that are already released"), result.output)
        assertTrue(result.output.contains("com.example:lib:1.0"), result.output)
        assertEquals("released", File(cloneDir, pom).readText())
        assertEquals(seedCommit, remoteHead())
    }

    @Test
    fun `publish fails before publishing when the release version exists`() {
        val pom = "releases/com/example/lib/1.0/lib-1.0.pom"
        seedRemote(pom)
        writeProject(version = "1.0")

        val result = runner("publish").buildAndFail()

        assertTrue(result.output.contains("Cannot publish versions that are already released"), result.output)
        assertEquals("released", File(cloneDir, pom).readText())
    }

    @Test
    fun `publishAndPush refuses to push changed files of a released version`() {
        seedRemote("releases/com/example/lib/1.0/lib-1.0.pom")
        writeProject(version = "1.1")
        runner("publishAndPush").build()
        val releasedCommit = remoteHead()
        writeProject(version = "1.0")
        runner("publish", "--offline").build()

        runner("publishAndPush", "-x", "publishLibPublicationToMaven-testRepository").buildAndFail()

        assertEquals(releasedCommit, remoteHead())
    }

    @Test
    fun `publishAndPush pushes a version that an earlier publish wrote only into the clone`() {
        seedRemote("README.md")
        writeProject(version = "1.0")
        runner("publish").build()

        runner("publishAndPush").build()

        assertTrue(remoteContains("releases/com/example/lib/1.0/lib-1.0.pom"))
    }

    @Test
    fun `publishAndPush publishes a snapshot version again`() {
        val seedCommit = seedRemote("releases/com/example/lib/1.0-SNAPSHOT/lib-1.0-SNAPSHOT.pom")
        writeProject(version = "1.0-SNAPSHOT")

        runner("publishAndPush").build()

        assertNotEquals(seedCommit, remoteHead())
    }

    private fun seedRemote(path: String): ObjectId {
        Git.init().setBare(true).setInitialBranch("master").setDirectory(remoteDir).call().close()
        commitToRemote(path)
        return remoteHead()
    }

    private fun commitToRemote(path: String) {
        val workDir = File(tempDir, "work-${System.nanoTime()}")
        Git.cloneRepository().setURI(remoteUrl()).setDirectory(workDir).call().use { git ->
            File(workDir, path).apply { parentFile.mkdirs() }.writeText("released")
            git.add().addFilepattern(".").call()
            val ident = PersonIdent("test", "test@example.com")
            git.commit().setMessage("release $path").setAuthor(ident).setCommitter(ident).setSign(false).call()
            git.push().setRemote("origin").setRefSpecs(RefSpec("HEAD:refs/heads/master")).call()
        }
    }

    private fun remoteHead(): ObjectId = Git.open(remoteDir).use { it.repository.resolve("refs/heads/master") }

    private fun remoteContains(path: String): Boolean = Git.open(remoteDir).use { git ->
        val repository = git.repository
        RevWalk(repository).use { walk ->
            val tree = walk.parseCommit(repository.resolve("refs/heads/master")).tree
            TreeWalk.forPath(repository, path, tree)?.use { true } ?: false
        }
    }

    private fun remoteUrl() = "file://${remoteDir.absolutePath}"

    private fun writeProject(version: String) {
        projectDir.mkdirs()
        File(projectDir, "settings.gradle.kts").writeText("rootProject.name = \"lib\"\n")
        File(projectDir, "gradle.properties").writeText("gitRepoHome=${File(tempDir, "home").absolutePath}\n")
        File(projectDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.ageet.git-repo-publish")
                `maven-publish`
            }
            group = "com.example"
            version = "$version"
            publishing {
                publications { create<MavenPublication>("lib") }
                repositories { git("${remoteUrl()}", "maven-test") }
            }
            """.trimIndent(),
        )
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*arguments, "--stacktrace")
}
