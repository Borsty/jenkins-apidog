# Apidog Plugin for Jenkins

Runs [Apidog](https://apidog.com) API tests from a Pipeline and publishes the results as Jenkins test results:

- **Every assertion is a Jenkins test** with history and trend, named scenario » request » check
- **Requests without an answer count as failed.** They are missing in the JUnit report of the Apidog CLI, so with
  `sh 'apidog run …'` and `junit` they are easy to overlook.
- **Summary on the build page** with links to the test and the report in Apidog
- **Survives a restart** of Jenkins: the tests go on, the step follows them again
- **The access token stays secret:** it is masked in the log, and the JSON report that contains it is deleted
- Works with apidog.com, Apidog Europe and collections exported to a file

![Results](docs/apidog.png)

## Setup

1. Install Node.js on the agent, for example with the [NodeJS plugin](https://plugins.jenkins.io/nodejs/) or a
   container. The step gets the Apidog CLI with `npx`.
2. Create an API access token in Apidog and store it as a *Secret text* credential.
3. Select the credential in *Manage Jenkins » System » Apidog*, or pass `credentialsId` in the step.

**Apidog Europe** accounts also need the *API base URL* `https://api.eu.apidog.com`.

With Configuration as Code:

```yaml
unclassified:
  apidog:
    credentialsId: "apidog"
    apiBaseUrl: "https://api.eu.apidog.com"   # only for Apidog Europe or on-premises
    cliVersion: "2"                           # optional
```

## Usage

```groovy
pipeline {
  agent any
  tools { nodejs 'node22' }
  stages {
    stage('API tests') {
      steps {
        apidogRun suite: '981', project: '373200', environment: '521846',
                  envVars: [baseUrl: 'https://test.example.com'],
                  secretVars: [apiKey: 'shop-api-key']
      }
    }
  }
}
```

The IDs are in the command on the CI/CD tab in Apidog. Write them in quotes.

To test the host of the current build, use `{{baseUrl}}` as the base URL in Apidog and set it with `envVars`.

| Parameter | |
|---|---|
| `scenario`, `folder`, `suite`, `testCase`, `collection` | What to run, exactly one of them. `collection` is an exported file in the workspace and needs no token. |
| `environment` | ID of the Apidog environment |
| `project`, `branch` | Project ID and name of a branch |
| `envVars`, `globalVars` | Override variables |
| `secretVars` | `[variable: 'credentials-id']`, secret text |
| `onFailure` | `failure` (default), `unstable` or `ignore` |
| `iterations`, `iterationData` | Repeated or data-driven runs |
| `uploadReport` | Also upload the report to Apidog; the build page links to it |
| `htmlReport` | Archive the HTML report of the CLI |
| `credentialsId`, `apiBaseUrl` | Instead of the global configuration |
| `executable` | An installed CLI, such as `apidog`, instead of `npx apidog-cli` |
| `extraArgs` | More options of `apidog run`, such as `['--on-error', 'continue']` |

### Return value

```groovy
def tests = apidogRun suite: '981', project: '373200', environment: '521846', onFailure: 'unstable'
if (!tests.passed) {
  echo "${tests.failCount} of ${tests.totalCount} checks failed: ${tests.testUrl}"
}
```

`apidogRun` returns a map:

| Key | Type | | Example |
|---|---|---|---|
| `passed` | Boolean | Whether all checks passed | `true` |
| `totalCount` | Number | Checks: assertions, and for requests without any, whether they were answered | `24` |
| `passCount` | Number | Checks that passed | `24` |
| `failCount` | Number | Checks that failed | `0` |
| `requests` | Number | Requests, as counted by the CLI | `8` |
| `testUrl` | String | Link to the scenario or suite in Apidog, `null` for `folder`, `testCase` and `collection` | `https://…/api-test/suite-981` |
| `reportUrl` | String | Link to the uploaded report, `null` without `uploadReport` | `https://…/test-report/123` |

With `onFailure: 'failure'`, the default, failed tests fail the step and it returns nothing.

## Works well with

Optional, this plugin needs none of them:

- [Docker Service](https://github.com/Borsty/jenkins-docker-service) starts the service on the node for the tests:
  `envVars: [baseUrl: env.SERVICE_URL]`
- [Nomad Deploy](https://github.com/Borsty/jenkins-nomad-deploy) deploys a canary, which can be tested before all users get the new version:
  `envVars: [baseUrl: "http://${shop.canaries[0].ports.http}"]`

## Good to know

- The CLI only accepts secrets on its command line. Other users of the agent can see them in the process list while
  the tests run.
- The tests go on while Jenkins restarts or the agent connection is lost for up to 30 minutes. The step follows them
  again afterwards. This needs an agent that keeps running, not one inside the Jenkins process or container.
- While the tests run, the unmasked output of the CLI is in the temporary directory of the workspace, as with `sh`.
- If the agent never comes back, the JSON report with the access token stays there, readable only for the agent user.
- For folders and suites, the CLI writes the names of the requests only to its output. If the output does not match
  the report, for example with loops in a scenario, requests are numbered.
- Tested with apidog-cli 2.2.12.

This plugin is not made or endorsed by Apidog.

## Development

`mvn verify` builds and tests the plugin, `mvn hpi:run` starts a Jenkins with it. Needs JDK 21 and Maven 3.9.6 or newer.

## License

[MIT](LICENSE)
