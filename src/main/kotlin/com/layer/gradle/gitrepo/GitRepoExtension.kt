package com.layer.gradle.gitrepo

import org.gradle.api.Action
import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.ArtifactRepository
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import java.io.File

class GitRepoExtension internal constructor(
    private val context: GitRepoContext,
    private val repositoryHandler: RepositoryHandler,
    private val prepareOnConfiguration: Boolean = true,
    private val onRepositoryAdded: (MavenArtifactRepository, LocalRepo) -> Unit = { _, _ -> },
) {
    fun github(org: String, repo: String, branch: String = GitRepoPlugin.DEFAULT_BRANCH, type: String = GitRepoPlugin.DEFAULT_TYPE, name: String = "github"): ArtifactRepository {
        return addLocalRepo(LocalRepo(context.repositoryDir(org), repo, "git@github.com:$org/$repo.git", branch), type, name)
    }

    fun bitbucket(org: String, repo: String, branch: String = GitRepoPlugin.DEFAULT_BRANCH, type: String = GitRepoPlugin.DEFAULT_TYPE, name: String = "bitbucket"): ArtifactRepository {
        return addLocalRepo(LocalRepo(context.repositoryDir(org), repo, "git@bitbucket.org:$org/$repo.git", branch), type, name)
    }

    fun git(gitUrl: String, name: String, branch: String = GitRepoPlugin.DEFAULT_BRANCH, type: String = GitRepoPlugin.DEFAULT_TYPE, mavenName: String = name): ArtifactRepository {
        return addLocalRepo(LocalRepo(context.repositoryDir(name), name, gitUrl, branch), type, mavenName)
    }

    private fun ensureLocalRepo(localRepo: LocalRepo) {
        if (context.isOffline) return
        if (GitRepoPlugin.localReposCache.contains(localRepo)) return

        GrgitHelper.ensureLocalRepo(localRepo.directory, localRepo.name, localRepo.gitUrl, localRepo.branch, false)
        GitRepoPlugin.localReposCache.add(localRepo)
    }

    private fun addLocalRepo(localRepo: LocalRepo, type: String, name: String): ArtifactRepository {
        if (prepareOnConfiguration) ensureLocalRepo(localRepo)
        val repository = repositoryHandler.maven(Action { repo ->
            repo.name = name
            repo.url = File(localRepo.repoDir, type).toURI()
        })
        onRepositoryAdded(repository, localRepo)
        return repository
    }
}
