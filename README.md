# patchme

Scan your built Spring Boot application and see which vulnerable dependencies to fix first, and what the fix will take.

- **What to fix first.** Vulnerabilities are ordered by known exploitation (CISA KEV), then the chance of exploitation (EPSS), then severity.
- **Whether your code reaches it.** You see the call path from your HTTP endpoint to the vulnerable method, and whether that endpoint is public.
- **What the upgrade breaks.** You see which of your own methods no longer compile with the fixed version, and the new signatures.

patchme reads your JAR and never runs it. It needs no account and uses no AI.

![Scanning an application, then reading the call path and what the upgrade breaks](docs/demo.gif)

## What it can do

**Find vulnerabilities**
- Reads Spring Boot JARs and WARs built with Maven or Gradle, and CycloneDX SBOMs in JSON.
- Checks every library it can identify, also those that other libraries bring in, and lists the ones it could not check.
- Orders the vulnerabilities and gives the reason for each place in the order.

**Trace call paths**
- Starts from your endpoints: annotated controllers and functional routes.
- Follows injected beans, interfaces, lambdas and calls from one library into another.
- Shows the full path from the endpoint to the vulnerable method.
- Says whether the endpoint is public or protected, for common Spring Security rules.

**Plan the upgrade**
- Suggests a fixed version, and the lines for `pom.xml` or `build.gradle`.
- Puts upgrades in order, because a newer Spring Boot can fix several libraries at once.
- Says if the new version still has other known vulnerabilities, or is a new major version.

**Check what the upgrade breaks**
- Finds removed or changed methods, fields and classes that your code uses, new methods you must implement, and new checked exceptions.
- Gives the class, method and line in your code, with the old and new signatures.
- For Spring Boot, also checks the libraries whose versions it sets.

It does not change your project, prove that a vulnerability can be exploited, or detect changes in behaviour.

## Install

You need Java 17 or newer, 3 GB of free memory and an internet connection.

1. Download the patchme zip from [Releases](../../releases) and unpack it.
2. Open a terminal in the unpacked folder, and add that folder to the `PATH` of the terminal:

   Windows (PowerShell):
   ```powershell
   $env:PATH = "$PWD;$env:PATH"
   ```
   macOS or Linux:
   ```sh
   export PATH="$PWD:$PATH"
   ```
3. Check that it works:
   ```
   patchme --version
   ```

The `PATH` is only set for that terminal. To keep it, add the folder in your system settings or shell profile.

## Scan your application

Build your project as you normally do, and give patchme the Spring Boot JAR or WAR:

```
patchme scan target/your-app.jar > report.json
```

With Gradle, the JAR is in `build/libs`. A small application takes one to two minutes.

## Read the report

The report is JSON, with the most urgent vulnerability first. To list those that your endpoints reach:

Windows (PowerShell):
```powershell
$report = Get-Content report.json | ConvertFrom-Json
$report.findings | where { $_.reachability.verdict -eq 'Reachable' } | select package, version, fixedVersion, summary
```

macOS or Linux, with [jq](https://jqlang.org):
```sh
jq '.findings[] | select(.reachability.verdict == "Reachable") | {package, version, fixedVersion, summary}' report.json
```

### A vulnerability

Each entry in `findings` is one vulnerability in one library. This one is shortened from the [sample report](docs/sample-report.json):

```json
{
  "priority" : { "rank" : 2, "reason" : "Not in CISA KEV; EPSS 99.5%; severity HIGH" },
  "aliases" : [ "CVE-2022-1471" ],
  "package" : "org.yaml:snakeyaml",
  "version" : "1.33",
  "fixedVersion" : "2.0",
  "upgrade" : 8,
  "reachability" : {
    "verdict" : "Reachable",
    "endpoint" : "POST /documents/settings",
    "exposure" : "Unknown",
    "callPath" : [
      "bench.Documents.settings",
      "org.yaml.snakeyaml.Yaml.load",
      "...",
      "org.yaml.snakeyaml.constructor.Constructor.getClassForName"
    ]
  }
}
```

| Verdict | What it means |
|---|---|
| Reachable | An endpoint can call the vulnerable method. Look at these first. It does not prove that the vulnerability can be exploited. |
| No path found | No call path was seen. That lowers the urgency, but does not prove there is none. |
| Unknown | patchme cannot tell, and `reason` says why. Go by the priority. |

Expect many Unknown verdicts, mostly for Tomcat and Spring itself, because those run around your endpoints: 100 of 105 in the sample report.

`exposure` is Public or Protected if a Spring Security rule says so, and otherwise Unknown.

### The upgrade

`upgrade` is the `id` of an entry in `upgrades`. That entry has:

- `how`: what to do, and what to upgrade before it.
- `maven` or `gradle`: the lines to add to your build file, also for libraries you do not declare yourself.
- `codeCheck`: which of your methods no longer compile. For example:

```json
{
  "change" : "Signature changed",
  "class" : "bench.Documents",
  "method" : "safeYaml",
  "line" : 36,
  "before" : "public org.yaml.snakeyaml.constructor.SafeConstructor()",
  "after" : [ "public org.yaml.snakeyaml.constructor.SafeConstructor(org.yaml.snakeyaml.LoaderOptions)" ]
}
```

Changes in behaviour are not detected, so run your tests after every upgrade. Then build and scan again.

### What was not checked

`notChecked` lists the libraries that could not be checked, and `warnings` says what else went wrong. Look at both before you trust a short report. If a warning is about a failed lookup, scan again later.

## What leaves your machine

Your JAR and your code stay on your machine. patchme does send:

| To | What |
|---|---|
| api.osv.dev | Names and versions of your dependencies |
| api.first.org | Ids of the CVEs found |
| api.deps.dev | Names of vulnerable libraries, and checksums of JARs that do not say what they are |

It also downloads the list of exploited vulnerabilities from CISA, fixes from github.com and library versions from repo1.maven.org.

## How far to trust it

These figures are from small sample applications made for testing patchme. Expect lower ones for your application.

- **Verdicts:** of 49 vulnerabilities with a known answer, patchme gets 18 right, gives 9 false alarms and answers Unknown for 22. For a short list of well-known vulnerabilities, the vulnerable method was checked by hand. With that list, which is on by default, it gets 43 right and none wrong. It never said "No path found" for a method that can be reached.
- **Upgrades:** over 133 upgrades, it predicted 69 of the 72 places that no longer compile, without false alarms. It was improved on these same applications.

`methodsFrom` in the report says how the vulnerable method was found. If `approximate` is true, check the advisory before you rely on the verdict.

The details are in [how this was measured](benchmark/README.md), and in the results for [verdicts](benchmark/RESULTS.md) and [upgrades](benchmark/UPGRADES.md).

## Good to know

- Only Java and Spring Boot are supported.
- A CycloneDX SBOM in JSON works in place of a JAR. Then you get the ranking and the upgrades, but no call paths and no check of your code.
- `patchme help scan` shows all options.
- If your system cannot run the `patchme` file, use `java -Xmx3g -jar patchme.jar scan your-app.jar`.

## Build it yourself

```
./mvnw package
```

Then add the `bin` folder to your `PATH`.

## Credits

Vulnerability data comes from [OSV](https://osv.dev) and the [GitHub Advisory Database](https://github.com/github/advisory-database) (CC-BY 4.0), [EPSS](https://www.first.org/epss) by FIRST, and the [CISA KEV catalog](https://www.cisa.gov/known-exploited-vulnerabilities-catalog). Call graphs are built with [SootUp](https://github.com/soot-oss/SootUp) (LGPL 2.1). See [THIRD-PARTY.md](THIRD-PARTY.md) for the other libraries and sources.
