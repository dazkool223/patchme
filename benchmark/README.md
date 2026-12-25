# Reachability benchmark

Seven small Spring Boot applications with old libraries, and the right answer for each vulnerability in their `expected.json`. Never deploy them.

| Application | Build | What it shows |
|---|---|---|
| direct | Maven | Endpoints that call the vulnerable method |
| harmless | Maven | The same libraries, used in ways that are not vulnerable |
| wiring | Maven | Injected interfaces, inherited and functional routes, lambdas, a filter and security rules |
| reflection | Maven | A call through reflection |
| json-tree, json-typed | Maven | Jackson, with and without classes to fill |
| chain | Gradle | Vulnerable libraries that only other libraries use |

## Run it

```
./mvnw package
./mvnw -f benchmark/apps/pom.xml package
(cd benchmark/apps/chain && ./gradlew bootJar)
java -Xmx3g -cp cli/target/patchme.jar benchmark/Benchmark.java
```

It takes about 10 minutes and writes `RESULTS.md`. It skips applications without an `expected.json`. It reads the live advisories, so results can change when those do.

## How to read the results

- The answers were written before the first scan. Each was checked by running the application and recording whether the vulnerable method ran.
- Only vulnerabilities with a known answer count. Others, mostly in Spring and Tomcat, are left out.
- **The figures without the hand-checked list are the ones to expect for other applications.** The list was made for exactly these vulnerabilities, so the figures with it show how good the call paths are when the vulnerable method is known.
- The applications are small and were written for this, so real ones can give other figures.

# Upgrade benchmark

Compares the Breaking changes in the report with what the compiler says. `UpgradeBenchmark.java` follows the instructions of each suggested upgrade in a copy of the project, lets Maven or Gradle choose the libraries, and compiles the unchanged source. It compiles only the applications in `apps`, and runs none of them.

Three more applications are only for this. The other seven compile after every suggested upgrade, so alone they could only show false alarms.

| Application | Build | What it uses |
|---|---|---|
| old-text | Maven | Guava 19, jsoup, OkHttp 3 and Commons Compress |
| old-office | Maven | POI 3, PDFBox 2 and SnakeYAML 1 |
| old-spring | Maven | Spring Boot 2.7 with web, security and Thymeleaf |

After building as above:

```
java -Xmx3g -cp cli/target/patchme.jar benchmark/UpgradeBenchmark.java
```

It takes about 15 minutes and writes `UPGRADES.md`. Give a file for the results and the names of applications to check only those: `... UpgradeBenchmark.java target/upgrades.md old-text`. The published results were made in two such parts at the same time and put together.

## How to read the results

- The source of the three applications was written before the first prediction for it, and was not changed after.
- **The first run was worse than the published one.** It found 52 of 58 broken places for single libraries, with 2 false alarms, and none of 14 for Spring Boot. The causes were then fixed in the engine. The published figures are for the same applications, so other applications can give lower ones.
- What is still missed has one cause: `HttpMethod` is no longer an enum in Spring 6, so it cannot be in an `EnumSet`. That is a rule about generic types, which the check does not look at.
- A place counts once, even if several things in it break. That the place is right does not prove that the reason in the report is.
- Upgrades of the same library to different versions count separately, so the same place can count more than once.
