# Benchmark results

Made by Benchmark.java on 2026-12-25.

| | Correct | Wrong | Unknown | Missed | False alarms | Endpoint and Exposure right |
|---|---|---|---|---|---|---|
| Without the hand-checked list | 18 of 49 | 9 | 22 | 0 | 9 | 11 of 13 |
| With the hand-checked list | 43 of 49 | 0 | 6 | 0 | 0 | 19 of 19 |

Missed: the verdict was No path found, but the method can be reached. False alarms: the verdict was
Reachable, but the method cannot be reached.

## Can be reached

| Application | Vulnerability | What the application does | Without the list | With the list |
|---|---|---|---|---|
| chain | CVE-2023-51074 | Reads a path with brackets | **Correct**: Reachable. POST /name, Unknown | **Correct**: Reachable. POST /name, Unknown |
| chain | CVE-2023-1370 | json-path parses with json-smart | **Correct**: Reachable. POST /name, Unknown | **Correct**: Reachable. POST /name, Unknown |
| chain | CVE-2023-3635 | okhttp unpacks the response with okio | **Correct**: Reachable. GET /fetch, Unknown | **Correct**: Reachable. GET /fetch, Unknown |
| chain | CVE-2024-26308 | A factory creates the reader for the type | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: Reachable. POST /unpack, Unknown |
| chain | CVE-2022-1471 | Loads YAML with the default constructor | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: Reachable. POST /yaml, Unknown |
| direct | CVE-2022-42889 | Replaces with every lookup | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: Reachable. GET /text, Unknown |
| direct | CVE-2022-36033 | Cleans with preserveRelativeLinks, through a service | **Correct**: Reachable. POST /html, Unknown | **Correct**: Reachable. POST /html, Unknown |
| direct | CVE-2021-29425 | Normalizes a file name | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: Reachable. GET /file, Unknown |
| direct | CVE-2024-47554 | Reads XML with XmlStreamReader | **Correct**: Reachable. POST /encoding, Unknown | **Correct**: Reachable. POST /encoding, Unknown |
| direct | CVE-2020-10683 | Reads XML with SAXReader and its defaults | **Correct**: Reachable. POST /xml, Unknown | **Correct**: Reachable. POST /xml, Unknown |
| direct | CVE-2023-5072 | Parses a JSON object | **Correct**: Reachable. POST /json, Unknown | **Correct**: Reachable. POST /json, Unknown |
| direct | CVE-2025-48734 | Reads a property by name | **Correct**: Reachable. GET /bean, Unknown | **Correct**: Reachable. GET /bean, Unknown |
| json-typed | CVE-2026-54514 | A field has the type InetSocketAddress | **Correct**: Reachable. POST /server, Unknown | **Correct**: Reachable. POST /server, Unknown |
| json-typed | CVE-2026-19032 | A field has the type Path | **Correct**: Reachable. POST /server, Unknown | **Correct**: Reachable. POST /server, Unknown |
| reflection | CVE-2022-42889 | Called through reflection | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Unknown**: Unknown. bench.Api.run uses reflection, so what it calls is not known |
| wiring | CVE-2020-8908 | Injected interface | **Correct**: Reachable. POST /open/dump, Public | **Correct**: Reachable. GET /open/storage, Public |
| wiring | CVE-2022-45688 | Route mapped in an interface | **Unknown**: Unknown. No endpoint was seen to call what the fix commit changed, but POST /admin/convert reaches org.json.XML.toJSONObject, which the fixed version also changed | **Correct**: Reachable. POST /admin/convert, Protected |
| wiring | CVE-2025-48924 | Lambda in a stream | **Correct**: Reachable. GET /types, Protected | **Correct**: Reachable. GET /types, Protected |
| wiring | CVE-2024-25710 | Task in a thread pool | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: Reachable. POST /open/dump, Public |
| wiring | CVE-2023-2976 | Functional route. It is public, but the tool does not read its path | **Correct**: Reachable. POST /open/dump, Public | **Correct**: Reachable. Functional route bench.Routes.buffer, Unknown |
| wiring | CVE-2022-36033 | A filter runs it for every request, so no endpoint is expected | **Unknown**: Unknown. Called by bench.HeaderFilter.doFilterInternal, which Spring or another library may run around the endpoints | **Unknown**: Unknown. Called by bench.HeaderFilter.doFilterInternal, which Spring or another library may run around the endpoints |

## Cannot be reached

| Application | Vulnerability | What the application does | Without the list | With the list |
|---|---|---|---|---|
| chain | CVE-2024-25710 | Archives are never read | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 5 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| chain | CVE-2022-42889 | Only capitalizes words | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 5 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| direct | CVE-2022-45688 | XML is never turned into JSON | **Correct**: No path found. None of the 7 endpoints was seen to call it. Calls that libraries make through reflection are not followed | **Correct**: No path found. None of the 7 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2022-42889 | Only capitalizes words | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2022-36033 | Parses HTML but does not clean it | **Wrong**: Reachable. POST /html, Unknown | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2021-29425 | Only copies a stream | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2024-47554 | Only copies a stream | **Wrong**: Reachable. POST /copy, Unknown | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2020-10683 | Only creates an element | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2023-5072 | Only writes JSON | **Wrong**: Reachable. GET /json, Unknown | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2022-45688 | Only writes JSON | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2025-48734 | Only converts a number | **Wrong**: Reachable. GET /number, Unknown | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2020-8908 | Only creates a list | **Unknown**: Unknown. No endpoint was seen to call what the fix commit changed, but GET /list reaches com.google.common.collect.ImmutableList.of, which the fixed version also changed | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2023-2976 | Only creates a list | **Unknown**: Unknown. No endpoint was seen to call what the fix commit changed, but GET /list reaches com.google.common.collect.ImmutableList.of, which the fixed version also changed | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2025-48924 | Only trims text | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2024-26308 | Only reads gzip | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| harmless | CVE-2024-25710 | Only reads gzip | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 8 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| json-tree | CVE-2026-54514 | InetSocketAddress is never read from JSON | **Wrong**: Reachable. POST /size, Unknown | **Unknown**: Unknown. No endpoint was seen to call it, but Spring uses this library and may call it around the endpoints |
| json-tree | CVE-2026-19032 | Path is never read from JSON | **Wrong**: Reachable. POST /size, Unknown | **Unknown**: Unknown. No endpoint was seen to call it, but Spring uses this library and may call it around the endpoints |
| json-tree | CVE-2026-59889 | JsonUnwrapped is never read from JSON | **Unknown**: Unknown. No endpoint was seen to call what the fix commit changed, but POST /size reaches com.fasterxml.jackson.databind.deser.BeanDeserializerBase.createContextual, which the fixed version also changed | **Correct**: No path found. It only runs for classes that use @JsonUnwrapped, and none was found |
| json-tree | CVE-2026-91777 | JsonIdentityInfo is never read from JSON | **Wrong**: Reachable. POST /size, Unknown | **Correct**: No path found. It only runs for classes that use @JsonIdentityInfo, and none was found |
| json-typed | CVE-2026-59889 | Not used: JsonUnwrapped | **Unknown**: Unknown. No endpoint was seen to call what the fix commit changed, but POST /server reaches com.fasterxml.jackson.databind.deser.std.FromStringDeserializer$Std._deserialize, which the fixed version also changed | **Correct**: No path found. It only runs for classes that use @JsonUnwrapped, and none was found |
| json-typed | CVE-2026-91777 | Not used: JsonIdentityInfo | **Wrong**: Reachable. POST /server, Unknown | **Correct**: No path found. It only runs for classes that use @JsonIdentityInfo, and none was found |
| reflection | CVE-2021-29425 | Only copies text | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Unknown**: Unknown. bench.Api.run uses reflection, so what it calls is not known |
| reflection | CVE-2024-47554 | Only copies text | **Wrong**: Reachable. GET /copy, Unknown | **Unknown**: Unknown. bench.Api.run uses reflection, so what it calls is not known |
| wiring | CVE-2022-42889 | Only capitalizes words | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 6 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| wiring | CVE-2021-29425 | Only copies text | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 6 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| wiring | CVE-2020-10683 | Only creates an element | **Correct**: No path found. None of the 6 endpoints was seen to call it. Calls that libraries make through reflection are not followed | **Correct**: No path found. None of the 6 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
| wiring | CVE-2024-26308 | Pack200 is never used | **Unknown**: Unknown. The fix changed too many methods to tell which one is vulnerable | **Correct**: No path found. None of the 6 endpoints was seen to call it. Calls that libraries make through reflection are not followed |
