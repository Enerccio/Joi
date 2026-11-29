# Moving Joi to llm-vaadin-commons

Marginalia's platform layer (`marginalia/platform`, artifact `marginalia-platform`, packages
`com.github.enerccio.marginalia.*`) became its own library: **llm-vaadin-commons**, repository `../llm-vaadin-commons`,
artifact `io.github.enerccio:llm-vaadin-commons`, version 1.0.0, no parent POM, packages
`com.github.enerccio.llm.commons.*`. It no longer names Marginalia anywhere: what an application shows or stores comes
from the application. Written 2026-11-29 against Marginalia's branch `platform-split`.

This file is the guide for that change in Joi. **Do it as its own piece of work**, in a separate change; nothing
in Joi has been touched yet.

## 1. The dependency

- Replace the submodule `marginalia` (`url = ../marginalia`) with `llm-vaadin-commons` (`url = ../llm-vaadin-commons`),
  unless Joi still needs Marginalia's plugins (`anthropic`, `google-genai`, `grok`; see 6).
- In the POMs: `com.github.enerccio:marginalia-platform:${marginalia.version}` becomes
  `io.github.enerccio:llm-vaadin-commons:${llm-vaadin-commons.version}` (`1.0.0`), the same for the test-jar
  (`<type>test-jar</type>`, scope `test`). The library has no parent POM: it brings its own servlet API (`provided`)
  and plugin versions. Build it with `mvn install -DskipTests -f llm-vaadin-commons/pom.xml` (or as a module of Joi's
  reactor).

## 2. Packages

Every platform class keeps its subpackage and its simple name; only the prefix changes:

```
com.github.enerccio.marginalia.<sub>.<Class>   ->   com.github.enerccio.llm.commons.<sub>.<Class>
```

That covers the imports, the Spring XML (`class="..."`), `persistence.xml` (`<class>` and the packages to scan), the
`aop.xml` / AspectJ settings, the `@Configurable` and `@Extendable` packages named in config, logback logger names and
any string with a class name. A script is enough: replace the prefix for every class that exists under
`llm-vaadin-commons/src/main/java/com/github/enerccio/llm/commons` (and `src/test/java` for the test base), and leave
the rest alone. Joi's own classes and the plugin packages (`com.github.enerccio.marginalia.extensions.anthropic`, ...)
are not platform classes.

Moved before the split (Marginalia 1.9.1), so these change twice:

| Was | Is |
|---|---|
| `domain.service.impl.generation.dto.LLMChatMessage`, `LLMToolCall`, `LLMRole`, `LLMAttachment` | `domain.service.inference.*` |
| `ui.components.ThreadCopyRequestAttributes` | `bound.ThreadCopyRequestAttributes` |

## 3. Renamed types and names

| Was | Is |
|---|---|
| `extensions.MarginaliaExtension` | `extensions.ApplicationExtension` |
| `L.LABEL_APP_DESC` | gone from the platform (Marginalia's `M_L`); Joi supplies its own text |
| `L.LABEL_USED_OUTSIDE_MARGINALIA` | `L.LABEL_USED_OUTSIDE_THIS_APPLICATION` (*this application*: replace it with `LocalizationOverride.replace` if Joi wants its name there) |
| browser events `marginalia-shortcut`, `-visibility`, `-typing`, `-notification-permission` | `llmc-shortcut`, `llmc-visibility`, `llmc-typing`, `llmc-notification-permission` |
| JS globals `__marginaliaLeave`, `marginaliaKeyCombo`, `marginaliaKeys` | `__llmcLeave`, `llmcKeyCombo`, `llmcKeys` |
| custom element `marginalia-markdown-editor`, CSS highlight `marginalia-remembered-selection`, style id prefix `marginalia-extension-css-` | `llmc-markdown-editor`, `llmc-remembered-selection`, `llmc-extension-css-` |
| Handlebars data `marginalia.templateData`, `.literals`, `.templateKey` | `llmc.templateData`, `llmc.literals`, `llmc.templateKey` |
| constants `SessionCookie.SETTING`, `RuntimeInstrumentationInitializer.AGENT_PROPERTY`, `TimeSafeText.TIMEOUT_PROPERTY`, `StaleSaves.PROPERTY` | methods `setting()`, `agentProperty()`, `timeoutProperty()`, `property()` (built from the application id) |
| `ManualPage.WEB_BASE`, `SITE_BASE` | `webBase()`, `siteBase()` (from `application-manual`) |
| `HelpPrompts` | Marginalia's (not in the platform) |
| `ProgressBarDialog` protected `endWithoutResult()` / `isEndingWithoutResult()` | public |

Grep Joi's TypeScript, CSS and Java for the old event and element names; a listener on `marginalia-shortcut` silently
never fires.

## 4. The application names itself

Joi's `META-INF/build-info/build-info.properties` (or the `BuildInfo` it installs at its start with
`BuildInfo.install`) gets:

```properties
application-name=Joi
application-id=joi
application-manual=https://.../          # the published manual, or leave it out
joi-version=${project.version}
joi-build-timestamp=${maven.build.timestamp}
```

The **id** is the prefix of everything the platform stores or reads by name: the settings (`joi.x` system
properties, `JOI_X` environment), the data folder (`~/.joi` unless configured), browser storage keys, the saved-login
cookies (`_joi_rememberMe_*`), the database backups (`joi-*.sqlite`), temp files, the API realm and the label of the
derived secrets. Without it the id is `llmc` and the name *LLM Vaadin Commons*.

**Check what Joi stores today before choosing the id.** If Joi ran on the platform with Marginalia's names
(`marginalia.*` settings, `~/.marginalia`-style folder, `marginalia:` HMAC label), an existing installation keeps its
data only if those names stay: either keep the id that matches them, or move them once. The HMAC label is separate:
`Configuration.secretLabel` (Spring property) keeps the old `marginalia:` label while the id changes, so the derived
identifiers (session ids and similar) stay the same.

## 5. Login pages and the Jobs page

- `LoginCheckRoute.getAppAdditionalInformation()` is **abstract**: each login route of Joi returns its line (for
  example `BuildInfo.current().getNamedShortText()`).
- `JobsView` is **abstract** and has no `@Route`: Joi adds a subclass with `@Route("jobs")` and `@Configurable` that
  supplies the title, the description and the login line (Marginalia's is `MarginaliaJobsView`).
- The login texts that named Marginalia are neutral now; Joi's own wording goes into its bundles or a
  `LocalizationOverride`.

## 6. Plugins

The provider plugins `anthropic`, `google-genai` and `grok` stay in Marginalia's repository and in their
`com.github.enerccio.marginalia.extensions.*` packages, built against llm-vaadin-commons. If Joi loads them, it either
keeps the Marginalia submodule to build them, or copies what it needs; they import platform classes only.

## 7. Stored data

The platform's entity classes are not stored by name in Joi's tables unless Joi tags or attaches resources to a
platform entity (`t2e.clazz`, `resources.clazz` hold `Class.getName()` of the target). Check:

```sql
select distinct clazz from t2e;  select distinct clazz from resources;
```

A value starting with `com.github.enerccio.marginalia.` for a class that moved needs a Flyway migration
(`update ... set clazz = replace(clazz, 'com.github.enerccio.marginalia.', 'com.github.enerccio.llm.commons.')`, only
for the moved classes). Backups that carry such names need the same mapping on import.

## 8. Checks

- `grep -rn "enerccio.marginalia" --include='*.java' --include='*.xml' --include='*.ts'` outside the plugins finds
  nothing.
- Joi's `@PublicAPI` annotations that name a platform type change with the import; `PublicAPISignatureTest` (if Joi
  has one) prints the expected annotation.
- Full test suite with `clean`, then a run: login, settings, an AI, a chat, the jobs page, a database backup.
