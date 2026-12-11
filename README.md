[![](https://jitpack.io/v/atsushi-ageet/gradle-git-repo-plugin.svg)](https://jitpack.io/#atsushi-ageet/gradle-git-repo-plugin)

# The Gradle Git Repo Plugin

> This is a fork of the original gradle-git-repo-plugin by Layer.

This plugin allows you to add a git repository as a maven repo, even if the git
repository is private, similar to how CocoaPods works.

Using a github repo as a maven repo is a quick and easy way to host maven jars.
Private maven repos however, aren't easily accessible via the standard maven
http interface, or at least I haven't figured out how to get the authentication
right. This plugin simply clones the repo behind the scenes and uses it as a
local repo, so if you have permissions to clone the repo you can access it.

This plugin lets you tie access to your repository to github accounts, or any git repository
seamlessly. This is most useful if you've already set up to manage distribution
this way. Deliver CocoaPods and Maven artifacts with the same system, then sit
back and relax.

## Plugins

| Plugin ID | Use case |
|---|---|
| `com.ageet.git-repo` | Add git-hosted Maven repos in a project-level `repositories` block |
| `com.ageet.git-repo-settings` | Add git-hosted Maven repos via `dependencyResolutionManagement` (settings-level) |
| `com.ageet.git-repo-publish` | Publish and push artifacts to a git-hosted Maven repo |

## Setup

### Gradle Plugin Portal

No additional setup required. Plugins are resolved automatically by their ID.

### JitPack

Add the following to `settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        maven { url = uri("https://jitpack.io") }
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id.startsWith("com.ageet.git-repo")) {
                useModule("com.github.atsushi-ageet:gradle-git-repo-plugin:${requested.version}")
            }
        }
    }
}
```

## Usage

### Depending on git repos — project level

Apply the plugin in `build.gradle.kts`:

```kotlin
plugins {
    id("com.ageet.git-repo") version "3.2.0"
}

repositories {
    github("myorg", "maven-private")
    bitbucket("myorg", "maven-private")
    git("git@github.com:myorg/maven-private.git", "maven-private")
}
```

`build.gradle` (Groovy DSL):

```groovy
plugins {
    id 'com.ageet.git-repo' version '3.2.0'
}

repositories {
    github 'myorg', 'maven-private'
}
```

### Depending on git repos — settings level

Using `dependencyResolutionManagement` makes repositories available to all subprojects. Apply the plugin in `settings.gradle.kts`:

```kotlin
plugins {
    id("com.ageet.git-repo-settings") version "3.2.0"
}

dependencyResolutionManagement {
    repositories {
        github("myorg", "maven-private")
        mavenCentral()
    }
}
```

### Publishing to github repos

Apply `com.ageet.git-repo-publish` instead of `com.ageet.git-repo`. It automatically applies `com.ageet.git-repo` and adds the `publishAndPush` task, which publishes to git repos, then commits and pushes the published artifacts. Projects that only depend on git repos do not need it.

```kotlin
plugins {
    id("com.ageet.git-repo-publish") version "3.2.0"
    `maven-publish`
}

publishing {
    publications {
        // ...
    }
    repositories {
        github("myorg", "maven-private")
    }
}
```

Then run:

```
./gradlew publishAndPush
```

`publishAndPush` runs every task that publishes to a git repository. Then it commits the files of each publication (its version directory and the `maven-metadata.xml` files of the module) on the branch, and it pushes the branch to `origin`. Other files in the clone are not committed. The task makes one commit for each git repository. The commit message is `published artifacts for <group>:<artifact> <version>`, and it lists the publications separated by commas, for example `published artifacts for com.example:lib 1.0, com.example:lib-ktx 1.0`.

If the push is rejected because the remote branch moved, the task fetches the branch, rebases the commit onto it, and pushes again, up to 3 pushes in all. If another publication changed the same files (for example, a new version of the same module was published at the same time), the rebase stops and the task fails. Run `publishAndPush` again: the next build resets the clone to the remote branch.

Before any task runs, the build fetches the branch of each git repository that it publishes to, and it resets the clone to the remote branch. This also applies to `publish` and to the other tasks that publish to a git repository. These tasks are not compatible with the configuration cache.

A released version is never replaced. Before any task runs, the build fails if a publication's version directory (`<group path>/<artifact>/<version>`) already exists on the remote branch. Change the version and publish again. Versions that end in `-SNAPSHOT` can be published again. With `--offline`, the clone is not fetched or reset, and the check is skipped. The check includes publishing tasks that are skipped by `onlyIf`, because it runs before Gradle evaluates `onlyIf`. Disabled tasks are not checked. `publishAndPush` also fails if the clone has changes to files of a released version, for example after `publish --offline`.

`./gradlew publish` only writes the artifacts into the local clone. The next build that publishes to the repository resets the clone to the remote branch, so an updated `maven-metadata.xml` is lost unless you commit and push it first.

With `--offline`, `publishAndPush` publishes but does not commit or push.

## Settings

The following gradle properties affect cloning dependencies

- **offline** when defined, no network operations will be performed, the repos will be assumed to be in place
- **gitRepoHome** the base directory for cloning git repos, ~/.gitRepos by default


## Futures

It would be nice to make publishing seamless and completely
hide the locally cloned repo. That might require reimplementing maven
publishing though. The `maven-publish` plugin isn't amenable to having its
settings messed with after it's been applied unfortunately.

After long-term use, your git repo can get very large, and cloning it becomes slow

## Credits

Douglas Rapp

- http://github.com/drapp
- http://twitter.com/platykurtic
- douglas.rapp@gmail.com

## License

The gradle git repo plugin is available under the Apache 2 License. See the LICENSE file for more info.
