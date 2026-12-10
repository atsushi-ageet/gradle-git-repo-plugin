package com.layer.gradle.gitrepo

import org.ajoberstar.grgit.Grgit
import org.ajoberstar.grgit.auth.TransportOpUtil
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.PushCommand
import org.eclipse.jgit.api.RebaseCommand
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate

import java.util.concurrent.ConcurrentHashMap

final class GrgitPublisher {
    private static final ConcurrentHashMap<String, Object> REPO_LOCKS = new ConcurrentHashMap<>()

    private GrgitPublisher() {
        throw new AssertionError("No instances")
    }

    // Returns false when the paths have no changes to commit.
    static boolean commitAndPush(File repoDir, String branch, List<String> paths, String message, int maxAttempts) {
        synchronized (REPO_LOCKS.computeIfAbsent(repoDir.canonicalPath) { new Object() }) {
            Grgit git = Grgit.open(dir: repoDir)
            try {
                return commitAndPushOnBranch(git, branch, paths, message, maxAttempts)
            } catch (Exception e) {
                abortRebase(git.repository.jgit)
                throw e
            } finally {
                git.close()
            }
        }
    }

    private static boolean commitAndPushOnBranch(Grgit git, String branch, List<String> paths, String message, int maxAttempts) {
        Git jgit = git.repository.jgit
        if (jgit.repository.fullBranch != "refs/heads/${branch}".toString()) {
            // The clone is detached when a consumer repository prepared it first.
            jgit.branchCreate().setName(branch).setStartPoint(jgit.repository.resolve("HEAD").name).setForce(true).call()
            jgit.checkout().setName(branch).call()
        }

        def add = jgit.add()
        paths.each { add.addFilepattern(it) }
        add.call()
        def statusCommand = jgit.status()
        paths.each { statusCommand.addPath(it) }
        def status = statusCommand.call()
        if (status.added.empty && status.changed.empty) {
            return false
        }
        jgit.commit().setMessage(message).call()

        for (int attempt = 1; ; attempt++) {
            RemoteRefUpdate update = push(git, branch)
            switch (update.status) {
                case RemoteRefUpdate.Status.OK:
                case RemoteRefUpdate.Status.UP_TO_DATE:
                    return true
                case RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD:
                case RemoteRefUpdate.Status.REJECTED_REMOTE_CHANGED:
                    if (attempt >= maxAttempts) {
                        throw new IllegalStateException(
                            "the push to ${branch} was rejected ${attempt} times because the remote branch kept moving")
                    }
                    git.fetch()
                    rebase(jgit, branch)
                    break
                default:
                    String detail = update.message ? " (${update.message})" : ""
                    throw new IllegalStateException("the push to ${branch} failed with ${update.status}${detail}")
            }
        }
    }

    private static RemoteRefUpdate push(Grgit git, String branch) {
        String ref = "refs/heads/${branch}"
        PushCommand command = git.repository.jgit.push()
        TransportOpUtil.configure(command, git.repository.credentials)
        command.setRemote("origin").setRefSpecs(new RefSpec("${ref}:${ref}"))
        return command.call().collect { it.getRemoteUpdate(ref) }.find { it != null }
    }

    private static void rebase(Git jgit, String branch) {
        def result = jgit.rebase().setUpstream("refs/remotes/origin/${branch}").call()
        if (!result.status.successful) {
            Collection<String> paths = result.conflicts ?: result.uncommittedChanges ?: result.failingPaths?.keySet() ?:
                jgit.status().call().conflicting
            String detail = paths ? ": ${paths.sort().join(', ')}" : ""
            throw new IllegalStateException(
                "the commit could not be rebased onto origin/${branch} (${result.status}${detail})")
        }
    }

    private static void abortRebase(Git jgit) {
        if (jgit.repository.repositoryState.rebasing) {
            jgit.rebase().setOperation(RebaseCommand.Operation.ABORT).call()
        }
    }
}
