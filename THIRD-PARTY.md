# Third-party software and data

## In patchme.jar

All libraries are included unchanged, apart from their packaging into one JAR.

| Library | Licence |
|---|---|
| [SootUp](https://github.com/soot-oss/SootUp) 4.0.0 | LGPL 2.1 |
| [ASM](https://asm.ow2.io) | BSD 3-Clause |
| [SLF4J](https://www.slf4j.org) | MIT |
| [Jackson](https://github.com/FasterXML/jackson), [picocli](https://picocli.info), [Guava](https://github.com/google/guava) with Error Prone, J2ObjC and JSpecify annotations, [Gson](https://github.com/google/gson), Apache Commons IO, Lang and Text, Maven Artifact, Plexus Utils | Apache 2.0 |

The licence texts and notices are in `META-INF` and `licenses` in the JAR.

**SootUp** is covered by the GNU Lesser General Public License 2.1. Its source for the version in the JAR is next to the JAR in each release. To use patchme with a changed SootUp, install your version in your local Maven repository, set `sootup.version` in `pom.xml` to it, and run `./mvnw package`.

SootUp normally brings Graph4J, which has the GPL as its licence. patchme leaves that out and has its own class in its place (`CallStore`), so the JAR has no code from Graph4J.

## Data

patchme asks these services while it scans. None of them endorses it.

- **Advisories:** [OSV](https://osv.dev). Those for Maven packages come mostly from the [GitHub Advisory Database](https://github.com/github/advisory-database), licensed under [CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/). The sample report has titles, ids and version ranges from it.
- **Chance of exploitation:** [EPSS](https://www.first.org/epss) by FIRST.
- **Known exploitation:** the [CISA Known Exploited Vulnerabilities Catalog](https://www.cisa.gov/known-exploited-vulnerabilities-catalog), released under CC0 1.0.
- **Packages and versions:** [deps.dev](https://deps.dev), licensed under CC-BY 4.0, and [Maven Central](https://central.sonatype.com).
- **Fix commits:** the GitHub repositories that the advisories link to.
