# patchme

Dependency scanners give a Spring Boot application a long list of CVEs. patchme helps to decide which to fix first, and what that will take:

1. **Ranks** them: known to be exploited (CISA KEV), then likely to be exploited (EPSS), then severity.
2. **Shows whether an endpoint reaches the vulnerable method**, with the call path, and whether a Spring Security rule makes that endpoint public.
3. **Shows which of your own calls break** when you upgrade to the fixed version, with the old and new signatures.

It reads the built JAR and never runs it. There is no AI in it.

![Scanning a sample application, then reading the call path and what the upgrade breaks](docs/demo.gif)

## Try it

You need Java 17 or newer. Download the zip from [Releases](../../releases/latest), unpack it and add the folder to your `PATH`. Then build your application and run:

```
patchme scan your-app.jar > report.json
```

`patchme help scan` shows the options. Without the `PATH`, `java -Xmx3g -jar patchme.jar scan your-app.jar` does the same.

A scan of a small application takes one to two minutes on a laptop with 16 cores.

It takes a Spring Boot JAR or WAR, from Maven or Gradle. A CycloneDX SBOM in JSON works too, but then there are no call paths and no upgrade check, because those need the code.

To build patchme itself, run `./mvnw package` and add the `bin` folder to your `PATH`.

## What leaves your machine

Your JAR stays where it is. Names and versions of dependencies go to api.osv.dev, CVE ids to api.first.org, and names of vulnerable libraries and checksums of unidentified ones to api.deps.dev. Fixes are read from github.com and library versions from repo1.maven.org.

## The report

Part of the [sample report](docs/sample-report.json), of a [sample application](benchmark/apps/old-office) with old libraries:

```json
{
  "priority" : { "rank" : 2, "reason" : "Not in CISA KEV; EPSS 99.5%; severity HIGH" },
  "aliases" : [ "CVE-2022-1471" ],
  "package" : "org.yaml:snakeyaml",
  "version" : "1.33",
  "fixedVersion" : "2.0",
  "reachability" : {
    "verdict" : "Reachable",
    "endpoint" : "POST /documents/settings",
    "callPath" : [
      "bench.Documents.settings",
      "org.yaml.snakeyaml.Yaml.load",
      "...",
      "org.yaml.snakeyaml.constructor.Constructor.getClassForName"
    ]
  }
}
```

And one of the four places in that application that do not compile with the fixed version:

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

Each upgrade also has the lines to add to `pom.xml` or `build.gradle`, including for libraries that you do not declare yourself.

A verdict is one of:

- **Reachable**: there is a call path from an endpoint to the vulnerable method. That does not prove it can be exploited.
- **No path found**: no path was seen. That does not prove there is none, for example through reflection in a library.
- **Unknown**: with the reason. Expect many of these: 100 of the 105 vulnerabilities in the sample report, mostly in Tomcat and Spring, which run around your endpoints.

## How well it works

Measured on small sample applications that were written for this, so real ones can give other figures.

**Verdicts**, for 49 vulnerabilities with a known answer:

| | Correct | Wrong | Unknown |
|---|---|---|---|
| Vulnerable methods found automatically | 18 | 9 | 22 |
| With the list of methods checked by hand | 43 | 0 | 6 |

Expect the first row for your application, unless its vulnerabilities happen to be on that short list. All 9 wrong verdicts were false alarms; no reachable method was called unreachable.

**Upgrade check**, for 133 suggested upgrades, against what the compiler says:

| | Places that break | Predicted | False alarms |
|---|---|---|---|
| Single libraries | 58 | 56 | 0 |
| Spring Boot as a whole | 14 | 13 | 0 |

The first run was worse, with 52 of 58 and 0 of 14, and led to fixes in patchme. These figures are for the same applications after that, so they are on the high side.

[How this was measured](benchmark/README.md), and the full results for [verdicts](benchmark/RESULTS.md) and [upgrades](benchmark/UPGRADES.md).

## Limits

- Java and Spring Boot only.
- The upgrade check finds what no longer compiles. It does not find changes in behaviour, so run your tests after every upgrade.
- Many advisories do not name the vulnerable method. patchme then takes it from the fix commit, or compares the versions before and after the fix. The report says which, and marks the second as approximate.
- Only common Spring Security rules are understood. For the rest, the exposure of an endpoint is Unknown.

## Credits

Vulnerability data comes from [OSV](https://osv.dev) and the [GitHub Advisory Database](https://github.com/github/advisory-database) (CC-BY 4.0), [EPSS](https://www.first.org/epss) by FIRST, and the [CISA KEV catalog](https://www.cisa.gov/known-exploited-vulnerabilities-catalog). Call graphs are built with [SootUp](https://github.com/soot-oss/SootUp) (LGPL 2.1). See [THIRD-PARTY.md](THIRD-PARTY.md) for everything else.
