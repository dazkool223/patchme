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

It takes about 10 minutes and writes `RESULTS.md`. It reads the live advisories, so results can change when those do.

## How to read the results

- The answers were written before the first scan. Each was checked by running the application and recording whether the vulnerable method ran.
- Only vulnerabilities with a known answer count. Others, mostly in Spring and Tomcat, are left out.
- **The figures without the hand-checked list are the ones to expect for other applications.** The list was made for exactly these vulnerabilities, so the figures with it show how good the call paths are when the vulnerable method is known.
- The applications are small and were written for this, so real ones can give other figures.
