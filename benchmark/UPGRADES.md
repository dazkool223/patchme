# Upgrade check results

Made by UpgradeBenchmark.java on 2026-12-25.

| Upgrades | Checked | That break something | Broken places | Predicted | Missed | False alarms |
|---|---|---|---|---|---|---|
| Of single libraries | 123 | 12 | 58 | 56 | 2 | 0 |
| Of Spring Boot as a whole | 10 | 1 | 14 | 13 | 1 | 0 |

A place is a method that does not compile after the upgrade, or a class for what is in no method. Missed: it
does not compile, and the report did not say so. False alarm: the report said so, but it compiles.

## Per upgrade

| Application | Upgrade | Result in the report | Broken places | Predicted | Missed | False alarms |
|---|---|---|---|---|---|---|
| chain | org.springframework.boot:spring-boot-autoconfigure and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.apache.tomcat.embed:tomcat-embed-websocket and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.apache.commons:commons-text 1.9 → 1.10.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.springframework:spring-webmvc and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.apache.commons:commons-lang3 3.13.0 → 3.18.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | com.squareup.okio:okio-jvm 3.0.0 → 3.4.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | net.minidev:json-smart and 1 more 2.4.8 → 2.4.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | com.fasterxml.jackson.core:jackson-annotations and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.apache.commons:commons-compress 1.21 → 1.26.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | com.jayway.jsonpath:json-path 2.8.0 → 2.9.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.yaml:snakeyaml 1.33 → 2.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| chain | org.springframework:spring-webmvc and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.apache.commons:commons-text 1.9 → 1.10.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | commons-io:commons-io 2.6 → 2.14.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.dom4j:dom4j 2.1.1 → 2.1.3 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.apache.commons:commons-lang3 3.13.0 → 3.18.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | commons-beanutils:commons-beanutils 1.9.4 → 1.11.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.jsoup:jsoup 1.15.2 → 1.23.2 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.json:json 20220320 → 20231013 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.json:json 20220320 → 20230227 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.json:json 20220320 → 20260719 | No breaking changes found | 0 | 0 | 0 | 0 |
| direct | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.apache.commons:commons-text 1.9 → 1.10.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | commons-io:commons-io 2.6 → 2.14.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.dom4j:dom4j 2.1.1 → 2.1.3 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.apache.commons:commons-lang3 3.12.0 → 3.18.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | commons-beanutils:commons-beanutils 1.9.4 → 1.11.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.jsoup:jsoup 1.15.2 → 1.23.2 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.apache.commons:commons-compress 1.21 → 1.26.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | com.google.guava:guava 31.1-jre → 32.0.0-jre | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.json:json 20220320 → 20231013 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.json:json 20220320 → 20230227 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.json:json 20220320 → 20260719 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| harmless | com.google.guava:guava 31.1-jre → 33.7.2-jre | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-tree | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| json-typed | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.apache.pdfbox:pdfbox and 1 more 2.0.20 → 2.0.24 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.yaml:snakeyaml 1.33 → 2.0 | Breaking changes found | 4 | 4 | 0 | 0 |
| old-office | org.apache.xmlbeans:xmlbeans 2.6.0 → 3.0.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | Breaking changes found | 5 | 5 | 0 | 0 |
| old-office | org.apache.poi:poi-ooxml and 2 more 3.17 → 4.1.1 | Breaking changes found | 2 | 2 | 0 | 0 |
| old-office | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.apache.tomcat.embed:tomcat-embed-core and 2 more 9.0.83 → 9.0.124 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 5.3.38 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 5.3.39 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.yaml:snakeyaml 1.30 → 1.32 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 5.8.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.thymeleaf:thymeleaf-spring5 and 1 more 3.0.15.RELEASE → 3.1.5.RELEASE | Breaking changes found | 2 | 2 | 0 | 0 |
| old-spring | com.fasterxml.jackson.core:jackson-databind and 2 more 2.13.5 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | ch.qos.logback:logback-classic and 1 more 1.2.12 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.17.2 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.yaml:snakeyaml 1.30 → 2.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | Breaking changes found | 10 | 9 | 1 | 0 |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 7.0.9 | Breaking changes found | 2 | 2 | 0 | 0 |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | Breaking changes found | 14 | 13 | 1 | 0 |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 6.5.11 | Breaking changes found | 2 | 2 | 0 | 0 |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | Breaking changes found | 14 | 13 | 1 | 0 |
| old-text | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.apache.commons:commons-compress 1.18 → 1.26.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.jsoup:jsoup 1.14.2 → 1.23.2 | Breaking changes found | 2 | 2 | 0 | 0 |
| old-text | com.squareup.okio:okio 1.17.2 → 1.17.6 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | com.google.guava:guava 19.0 → 24.1.1-jre | Breaking changes found | 3 | 3 | 0 | 0 |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | Breaking changes found | 6 | 6 | 0 | 0 |
| old-text | com.squareup.okhttp3:okhttp 3.14.9 → 4.9.2 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | Breaking changes found | 6 | 6 | 0 | 0 |
| reflection | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.apache.commons:commons-text 1.9 → 1.10.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | commons-io:commons-io 2.6 → 2.14.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.apache.commons:commons-lang3 3.13.0 → 3.18.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| reflection | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.springframework.boot:spring-boot and 1 more 3.2.0 → 3.5.14 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.apache.tomcat.embed:tomcat-embed-core and 2 more 10.1.16 → 10.1.62 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.apache.commons:commons-text 1.9 → 1.10.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.springframework:spring-core and 7 more 6.1.1 → 6.2.19 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | commons-io:commons-io 2.6 → 2.14.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.dom4j:dom4j 2.1.1 → 2.1.3 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.apache.commons:commons-lang3 3.12.0 → 3.18.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.springframework.security:spring-security-config and 3 more 6.2.0 → 6.5.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.jsoup:jsoup 1.15.2 → 1.23.2 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | com.fasterxml.jackson.core:jackson-databind and 2 more 2.15.3 → 2.18.11 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | ch.qos.logback:logback-classic and 1 more 1.4.11 → 1.5.34 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.apache.commons:commons-compress 1.21 → 1.26.0 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.apache.logging.log4j:log4j-to-slf4j and 1 more 2.21.1 → 2.25.5 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | com.google.guava:guava 31.1-jre → 32.0.0-jre | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.json:json 20220320 → 20231013 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.json:json 20220320 → 20230227 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.json:json 20220320 → 20260719 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | org.springframework:spring-core and 6 more 6.1.1 → 7.0.9 | No breaking changes found | 0 | 0 | 0 | 0 |
| wiring | com.google.guava:guava 31.1-jre → 33.7.2-jre | No breaking changes found | 0 | 0 | 0 | 0 |

## Every place

| Application | Upgrade | Place | Prediction | What the compiler says |
|---|---|---|---|---|
| old-office | org.yaml:snakeyaml 1.33 → 2.0 | bench.Documents$Strict.<init> | Correct | constructor SafeConstructor in class org.yaml.snakeyaml.constructor.SafeConstructor cannot be applied to given types; required: org.yaml.snakeyaml.LoaderOptions found:    no arguments reason: actual and formal argument lists differ in length |
| old-office | org.yaml:snakeyaml 1.33 → 2.0 | bench.Documents.safeYaml | Correct | constructor SafeConstructor in class org.yaml.snakeyaml.constructor.SafeConstructor cannot be applied to given types; required: org.yaml.snakeyaml.LoaderOptions found:    no arguments reason: actual and formal argument lists differ in length |
| old-office | org.yaml:snakeyaml 1.33 → 2.0 | bench.Documents.settings | Correct | incompatible types: java.lang.Class\<bench.Documents.Settings> cannot be converted to org.yaml.snakeyaml.LoaderOptions |
| old-office | org.yaml:snakeyaml 1.33 → 2.0 | bench.Documents.writeShort | Correct | constructor Representer in class org.yaml.snakeyaml.representer.Representer cannot be applied to given types; required: org.yaml.snakeyaml.DumperOptions found:    no arguments reason: actual and formal argument lists differ in length |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | bench.Sheets.color | Correct | no suitable constructor found for XSSFColor(java.awt.Color) constructor org.apache.poi.xssf.usermodel.XSSFColor.XSSFColor(org.apache.poi.xssf.usermodel.IndexedColorMap) is not applicable (argument mismatch; java.awt.Color cannot be converted to org.apache.poi.xssf.usermodel.IndexedColorMap) constructor org.apache.poi.xssf.usermodel.XSSFColor.XSSFColor(byte[]) is not applicable (argument mismatch; java.awt.Color cannot be converted to byte[]) |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | bench.Sheets.isText | Correct | incompatible types: org.apache.poi.ss.usermodel.CellType cannot be converted to int |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | bench.Sheets.oldFont | Correct | incompatible types: possible lossy conversion from int to short |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | bench.Sheets.oldStyle | Correct | incompatible types: org.apache.poi.ss.usermodel.HorizontalAlignment cannot be converted to short |
| old-office | org.apache.poi:poi-ooxml and 1 more 3.17 → 5.4.0 | bench.Sheets.type | Correct | cannot find symbol symbol:   method getCellTypeEnum() location: variable cell of type org.apache.poi.ss.usermodel.Cell |
| old-office | org.apache.poi:poi-ooxml and 2 more 3.17 → 4.1.1 | bench.Sheets.isText | Correct | incompatible types: org.apache.poi.ss.usermodel.CellType cannot be converted to int |
| old-office | org.apache.poi:poi-ooxml and 2 more 3.17 → 4.1.1 | bench.Sheets.oldStyle | Correct | incompatible types: org.apache.poi.ss.usermodel.HorizontalAlignment cannot be converted to short |
| old-spring | org.thymeleaf:thymeleaf-spring5 and 1 more 3.0.15.RELEASE → 3.1.5.RELEASE | bench.Views.servletResolver | Correct | cannot find symbol symbol:   class ServletContextTemplateResolver location: class bench.Views |
| old-spring | org.thymeleaf:thymeleaf-spring5 and 1 more 3.0.15.RELEASE → 3.1.5.RELEASE | bench.Views.web | Correct | incompatible types: javax.servlet.http.HttpServletRequest cannot be converted to org.thymeleaf.web.IWebExchange |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Errors.failed | Correct | cannot find symbol symbol:   method getStatus() location: variable e of type org.springframework.web.server.ResponseStatusException |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Errors.handleBindException | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Errors.handleMethodArgumentNotValid | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Errors.remote | Correct | incompatible types: org.springframework.http.HttpStatusCode cannot be converted to org.springframework.http.HttpStatus |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Orders$Log.intercept | Correct | cannot find symbol symbol:   method getMethodValue() location: variable request of type org.springframework.http.HttpRequest |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Orders.method | Correct | cannot find symbol symbol:   method resolve(java.lang.String) location: class org.springframework.http.HttpMethod |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Orders.reason | Correct | cannot find symbol symbol:   method getReasonPhrase() location: interface org.springframework.http.HttpStatusCode |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Orders.upload | Correct | cannot find symbol symbol:   class CommonsMultipartResolver location: class bench.Orders |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Orders.writes | **Missed** | no suitable method found for of(org.springframework.http.HttpMethod,org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E...) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) |
| old-spring | org.springframework:spring-core and 7 more 5.3.31 → 6.2.19 | bench.Views$Timer.preHandle | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 7.0.9 | bench.Login | Correct | cannot find symbol symbol: class WebSecurityConfigurerAdapter |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 7.0.9 | bench.Login.configure | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Errors.failed | Correct | cannot find symbol symbol:   method getStatus() location: variable e of type org.springframework.web.server.ResponseStatusException |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Errors.handleBindException | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Errors.handleMethodArgumentNotValid | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Errors.remote | Correct | incompatible types: org.springframework.http.HttpStatusCode cannot be converted to org.springframework.http.HttpStatus |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders$Log.intercept | Correct | cannot find symbol symbol:   method getMethodValue() location: variable request of type org.springframework.http.HttpRequest |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.code | Correct | cannot find symbol symbol:   method getStatusCodeValue() location: class org.springframework.http.ResponseEntity\<java.lang.String> |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.method | Correct | cannot find symbol symbol:   method resolve(java.lang.String) location: class org.springframework.http.HttpMethod |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.reason | Correct | cannot find symbol symbol:   method getReasonPhrase() location: interface org.springframework.http.HttpStatusCode |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.send | Correct | cannot find symbol symbol:   variable APPLICATION_JSON_UTF8 location: class org.springframework.http.MediaType |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.upload | Correct | cannot find symbol symbol:   class CommonsMultipartResolver location: class bench.Orders |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.uri | Correct | cannot find symbol symbol:   method fromHttpUrl(java.lang.String) location: class org.springframework.web.util.UriComponentsBuilder |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Orders.writes | **Missed** | no suitable method found for of(org.springframework.http.HttpMethod,org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E...) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Views$Timer.preHandle | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework:spring-core and 6 more 5.3.31 → 7.0.9 | bench.Views.configurePathMatch | Correct | cannot find symbol symbol:   method setUseTrailingSlashMatch(boolean) location: variable configurer of type org.springframework.web.servlet.config.annotation.PathMatchConfigurer |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 6.5.11 | bench.Login | Correct | cannot find symbol symbol: class WebSecurityConfigurerAdapter |
| old-spring | org.springframework.security:spring-security-config and 3 more 5.7.11 → 6.5.11 | bench.Login.configure | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Errors.failed | Correct | cannot find symbol symbol:   method getStatus() location: variable e of type org.springframework.web.server.ResponseStatusException |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Errors.handleBindException | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Errors.handleMethodArgumentNotValid | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Errors.remote | Correct | incompatible types: org.springframework.http.HttpStatusCode cannot be converted to org.springframework.http.HttpStatus |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Login | Correct | cannot find symbol symbol: class WebSecurityConfigurerAdapter |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Login.configure | Correct | method does not override or implement a method from a supertype |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Orders$Log.intercept | Correct | cannot find symbol symbol:   method getMethodValue() location: variable request of type org.springframework.http.HttpRequest |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Orders.method | Correct | cannot find symbol symbol:   method resolve(java.lang.String) location: class org.springframework.http.HttpMethod |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Orders.reason | Correct | cannot find symbol symbol:   method getReasonPhrase() location: interface org.springframework.http.HttpStatusCode |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Orders.upload | Correct | cannot find symbol symbol:   class CommonsMultipartResolver location: class bench.Orders |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Orders.writes | **Missed** | no suitable method found for of(org.springframework.http.HttpMethod,org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) method java.util.EnumSet.\<E>of(E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E,E,E,E) is not applicable (cannot infer type-variable(s) E (actual and formal argument lists differ in length)) method java.util.EnumSet.\<E>of(E,E...) is not applicable (inference variable E has incompatible bounds upper bounds: java.lang.Enum\<E> lower bounds: org.springframework.http.HttpMethod) |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Views$Timer.preHandle | Correct | cannot find symbol symbol:   class HttpServletRequest location: class bench.Views.Timer |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Views.servletResolver | Correct | cannot find symbol symbol:   class HttpServletRequest location: class bench.Views |
| old-spring | org.springframework.boot:spring-boot and 1 more 2.7.18 → 3.5.15 | bench.Views.web | Correct | cannot find symbol symbol:   class HttpServletRequest location: class bench.Views |
| old-text | org.jsoup:jsoup 1.14.2 → 1.23.2 | bench.Pages.clean | Correct | cannot find symbol symbol:   variable Whitelist location: class bench.Pages |
| old-text | org.jsoup:jsoup 1.14.2 → 1.23.2 | bench.Pages.cleanMore | Correct | cannot find symbol symbol:   class Whitelist location: class bench.Pages |
| old-text | com.google.guava:guava 19.0 → 24.1.1-jre | bench.Names.describe | Correct | cannot find symbol symbol:   method toStringHelper(bench.Names) location: class com.google.common.base.Objects |
| old-text | com.google.guava:guava 19.0 → 24.1.1-jre | bench.Names.none | Correct | \<T>emptyIterator() is not public in com.google.common.collect.Iterators; cannot be accessed from outside package |
| old-text | com.google.guava:guava 19.0 → 24.1.1-jre | bench.Names.orDefault | Correct | cannot find symbol symbol:   method firstNonNull(java.lang.String,java.lang.String) location: class com.google.common.base.Objects |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.ascii | Correct | cannot find symbol symbol:   variable ASCII location: class com.google.common.base.CharMatcher |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.describe | Correct | cannot find symbol symbol:   method toStringHelper(bench.Names) location: class com.google.common.base.Objects |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.length | Correct | method transform in class com.google.common.util.concurrent.Futures cannot be applied to given types; required: com.google.common.util.concurrent.ListenableFuture\<I>,com.google.common.base.Function\<? super I,? extends O>,java.util.concurrent.Executor found:    com.google.common.util.concurrent.ListenableFuture\<java.lang.String>,(String te[...]gth() reason: cannot infer type-variable(s) I,O (actual and formal argument lists differ in length) |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.log | Correct | method addCallback in class com.google.common.util.concurrent.Futures cannot be applied to given types; required: com.google.common.util.concurrent.ListenableFuture\<V>,com.google.common.util.concurrent.FutureCallback\<? super V>,java.util.concurrent.Executor found:    com.google.common.util.concurrent.ListenableFuture\<java.lang.String>,bench.Names.Printer reason: cannot infer type-variable(s) V (actual and formal argument lists differ in length) |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.none | Correct | \<T>emptyIterator() is not public in com.google.common.collect.Iterators; cannot be accessed from outside package |
| old-text | com.google.guava:guava 19.0 → 32.0.0-jre | bench.Names.orDefault | Correct | cannot find symbol symbol:   method firstNonNull(java.lang.String,java.lang.String) location: class com.google.common.base.Objects |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.ascii | Correct | cannot find symbol symbol:   variable ASCII location: class com.google.common.base.CharMatcher |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.describe | Correct | cannot find symbol symbol:   method toStringHelper(bench.Names) location: class com.google.common.base.Objects |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.length | Correct | method transform in class com.google.common.util.concurrent.Futures cannot be applied to given types; required: com.google.common.util.concurrent.ListenableFuture\<I>,com.google.common.base.Function\<? super I,? extends O>,java.util.concurrent.Executor found:    com.google.common.util.concurrent.ListenableFuture\<java.lang.String>,(String te[...]gth() reason: cannot infer type-variable(s) I,O (actual and formal argument lists differ in length) |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.log | Correct | method addCallback in class com.google.common.util.concurrent.Futures cannot be applied to given types; required: com.google.common.util.concurrent.ListenableFuture\<V>,com.google.common.util.concurrent.FutureCallback\<? super V>,java.util.concurrent.Executor found:    com.google.common.util.concurrent.ListenableFuture\<java.lang.String>,bench.Names.Printer reason: cannot infer type-variable(s) V (actual and formal argument lists differ in length) |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.none | Correct | \<T>emptyIterator() is not public in com.google.common.collect.Iterators; cannot be accessed from outside package |
| old-text | com.google.guava:guava 19.0 → 33.7.2-jre | bench.Names.orDefault | Correct | cannot find symbol symbol:   method firstNonNull(java.lang.String,java.lang.String) location: class com.google.common.base.Objects |
