# Jakarta Data support — design

**Status:** awaiting approval 2026-12-16

## Why

jpa-utils' repository and paging support is built on Spring Data JPA (`SearchableRepository`, `Paginator`).
Jakarta Data is the Jakarta EE standard for repositories. Hibernate implements it, generating repository classes
at compile time with `hibernate-processor`, and those classes run on a `StatelessSession`. Apps that want the
standard API should get the same `@Searchable` search and the same `PageSpec` → `PageDto` paging as Spring Data
apps get today, without giving up jpa-utils.

Spring Data JPA does not implement Jakarta Data, so this is a second, parallel path, not a replacement.

## Goals

- A Jakarta Data `SearchableRepository` that gives a Hibernate-generated repository the same `search(...)`
  semantics as the Spring one: `@Searchable` fields, match modes, word-by-word AND, LIKE escaping.
- A Jakarta Data `Paginator` that turns the same `PageSpec` + sort enum into a `PageRequest` + `Order<E>`, and turns
  a Jakarta Data `Page` into the same `PageDto`. Controllers, `PageParams` and `PageDto` JSON are unchanged.
- Spring Boot auto-configuration of the one bean the generated repositories need: a transaction-bound
  `StatelessSession`.
- jpa-utils ships the static metamodel for its mapped superclasses (`BaseEntity_`, `_BaseEntity`, and the same for
  `AuditableEntity`), so apps that run `hibernate-processor` can compile entities that extend them.
- **Mixing is supported.** One app may use Spring Data repositories and Jakarta Data repositories together, on the
  same entities, under one `JpaTransactionManager`. This lets apps migrate one repository at a time. (Decided by
  James, 2026-12-16.)

## Non-goals (this round)

- Replacing or changing the Spring Data path. Its public API stays exactly as it is.
- Auditing on the Jakarta Data path. Jakarta Data has none, and Spring's auditing listener doesn't run on
  Jakarta Data writes (constraint 8). `AuditableEntity` stays Spring-only: apps write auditable entities through
  Spring Data. (Decided by James, 2026-12-16.) A Spring-free, Hibernate-native auditable base class is a possible
  follow-up.
- Jakarta Data 1.1 `Restriction`-based search. Hibernate 7.4 ships Jakarta Data 1.0.1.
- Cursor paging (`CursoredPage`).
- Wiring for CDI/Quarkus. The `org.jwcarman.jpa.data` package is kept free of Spring so it could work there, but only
  Spring is set up and tested.
- Updating the agent skill under `plugins/jpa-utils`. It was measured against the Spring path; changing it means
  re-running its evals. That is a follow-up.

## Anti-goals

- Search or paging that behaves differently on the Jakarta Data path than on the Spring Data path for the same
  input.
- Breaking existing Spring Data apps, for example by shipping metamodel classes that fail to load when
  `jakarta.data-api` is not on the classpath.
- Any warning suppression (`@SuppressWarnings`) or unchecked casts to make the generics work.

## Constraints (proven in a spike)

A throwaway spike (Spring Framework 7.1.0, Hibernate 7.4.17, `jakarta.data-api` 1.0.1, H2) established:

1. **A generic library parent interface works**, with Hibernate generating the implementation of the app's
   repository. The generated class implements a `StatelessSession session()` accessor declared on the parent, and the
   parent's default methods can use it.
2. **The parent must not extend `CrudRepository<E, K>`.** The processor rejects that with "repository does not have
   a well-defined primary entity type for inherited member 'deleteById'". Apps declare both:
   `interface BookRepository extends CrudRepository<Book, UUID>, SearchableRepository<Book, UUID>`.
3. **Abstract methods the processor doesn't recognise make it skip the whole repository**, with only a compiler
   warning and a successful build. An abstract `Class<E> entityClass()` on the parent does this. What works: the
   parent declares it abstract and the app's repository overrides it with a default method:
   `default Class<Book> entityClass() { return Book.class; }`. If an app forgets it, the repository isn't generated
   and Spring fails at startup with a missing bean. Resolving the class by reflection instead needs an unchecked
   cast, which the anti-goals rule out.
4. **The metamodel for `BaseEntity` is missing.** `hibernate-processor` generates `Book_ extends BaseEntity_` and
   `_Book extends _BaseEntity`. Neither class exists in the jpa-utils jar, so compilation fails.
5. **Transactions.** Spring 7.1's `SharedSessionCreator.createSharedStatelessSession(SessionFactory)`, exposed as a
   `StatelessSession` bean, joins `JpaTransactionManager` transactions (Spring Boot's default). Rollback works, and
   an `EntityManager` in the same transaction sees rows the stateless session inserted. **Calling a repository outside
   a transaction fails** ("Could not obtain transaction-synchronized StatelessSession for current thread"), unlike
   Spring Data repositories.
6. **How generated repositories become Spring beans.** When Spring is on the build path, `hibernate-processor`
   annotates the generated class (`BookRepository_`) with `@Component`. Its constructor is annotated
   `@jakarta.inject.Inject` and takes an `ObjectProvider<StatelessSession>`. It lives in the app's repository package,
   so Spring Boot's normal component scan picks it up. The app needs `jakarta.inject:jakarta.inject-api` on its
   classpath (the generated code imports it), and a `StatelessSession` bean (provided by the auto-configuration below).
   Nothing else is needed.
7. **Mixing works.** With Spring Data JPA repositories and generated Jakarta Data repositories in one context, each
   kind sees rows the other wrote in the same transaction, and a rollback undoes writes from both.
8. **Auditing does not run on Jakarta Data writes.** With `@EnableJpaAuditing` and an `AuditorAware`, an
   `AuditableEntity` saved through Spring Data gets all four audit fields filled. Inserted through a Jakarta Data
   `CrudRepository`, all four stay null. Updated through one, `modifiedDate`/`modifiedBy` keep their old values.
   Spring's `AuditingEntityListener` is not invoked on stateless-session writes.
9. Hibernate's generated `@Find` methods return `jakarta.data.page.impl.PageRecord`, which is public API in
   `jakarta.data-api`. jpa-utils needs no `Page` implementation of its own.

## Approaches considered

- **A. A generic `SearchableRepository<E, K>` parent with `search` as default methods** — chosen. It works like the
  Spring version, so the docs and the habits carry over. The spike proved it works, with constraints 2 and 3.
- B. A static helper (`search(session, Book.class, term, pageRequest, order)`) that apps call from their own default
  method. Nothing for the processor to trip on, but boilerplate in every repository; the library exists to remove
  that. It remains the fallback if a future Hibernate version breaks A.
- C. Search as a Jakarta Data `Restriction` passed to an app-declared `@Find` method. Needs Jakarta Data 1.1, and
  match modes and LIKE escaping may not be expressible. Search would then behave differently than on Spring
  (anti-goal).

## Design

### Packages and dependencies

- New package `org.jwcarman.jpa.data` (no Spring imports):
  - `org.jwcarman.jpa.data.search.SearchableRepository`
  - `org.jwcarman.jpa.data.page.Paginator`
- New Spring Boot auto-configuration in `org.jwcarman.jpa.spring.data` (see below).
- `jakarta.data:jakarta.data-api` added as an **optional** dependency, with its version managed by
  `hibernate-platform` or pinned to what Hibernate 7.4.17 uses (1.0.1).
- `org.hibernate.orm:hibernate-core` moves from test scope to **optional** compile scope (the repository uses
  `StatelessSession`).
- `spring-orm` becomes an explicit optional dependency if it isn't already transitively present at compile time
  (needed for `SharedSessionCreator`).
- Target version: 0.3.0 (additive), with a CHANGELOG entry. *(My call.)*

### Shipped metamodel

- The jpa-utils build runs `hibernate-processor` over `src/main/java`, and the generated `BaseEntity_`,
  `_BaseEntity`, `AuditableEntity_`, `_AuditableEntity` go into the jar. The `AuditableEntity` ones are shipped
  only so that apps running `hibernate-processor` compile; they don't make auditing work on the Jakarta Data path.
- Supported range: Hibernate 7.4.x, the line Spring Boot 4.2 manages. The guide states it as the minimum.
  *(My call.)*
- Generated sources are excluded from Spotless, license headers, Javadoc, JaCoCo, PIT and Sonar.
- **Must be verified:** a Spring Data app *without* `jakarta.data-api` on its classpath still boots and runs. The
  `_X` classes reference `jakarta.data.metamodel` types; they must never be loaded on that path. The existing Spring
  integration tests run without `jakarta.data-api` on their test classpath, or a dedicated test proves this. If they
  do get loaded, ship only the JPA `X_` classes and document that Jakarta Data apps need the `_X` ones from
  somewhere else. Bring that back to James before choosing.

### `SearchableRepository<E, K>` (Jakarta Data)

```java
public interface SearchableRepository<E, K> {
  StatelessSession session();          // implemented by hibernate-processor
  Class<E> entityClass();              // overridden by the app: default Class<Book> entityClass() { return Book.class; }

  default Page<E> search(String term, PageRequest pageRequest, Order<E> order) { ... }
  default Page<E> search(String term, PageRequest pageRequest) { ... }
}
```

- Does **not** extend `CrudRepository` (constraint 2). The Javadoc, guide and examples always show the app's
  repository declaring both, plus the `entityClass()` one-liner (constraint 3).
- `search` builds a Criteria query on `session()`. The predicate is `Searchables.createSearchPredicate(term, root,
  cb)`, unchanged and shared with Spring, so semantics match by construction. A blank or null term matches every
  row, as on Spring.
- Ordering: each `Sort` in the `Order` becomes `cb.asc/desc` on the path (dotted paths walk `root.get(...)`);
  `ignoreCase()` wraps the path in `cb.lower(...)`. The two-argument overload, and an empty `Order`, sort by the
  entity's identifier, so offset paging is deterministic. *(My call.)*
- Paging: offset = `(page() - 1) * size()`, limit = `size()`. The count query runs only when
  `pageRequest.requestTotal()` is true. The result is a `PageRecord`.
- Only `PageRequest.Mode.OFFSET` is supported; a cursor request throws `IllegalArgumentException`. *(My call.)*
- `PersistenceException` is rethrown as `jakarta.data.exceptions.DataException`, as the generated methods do.
  *(My call.)*
- Javadoc states that calls must run inside a transaction (constraint 5), and that this fits the house rule that
  every service method is `@Transactional`.

### `Paginator` (Jakarta Data)

The same shape as the Spring `Paginator`: a configured, reusable, immutable object built with a `Consumer<Config>`
customizer.

```java
Paginator paginator = Paginator.of(Book.class, BookSort.class, cfg -> cfg.defaultSort(BookSort.TITLE).maxPageSize(50));

PageRequest pageRequest = paginator.pageRequestOf(spec);
Order<Book> order = paginator.orderOf(spec);
PageDto<BookDto> dto =
    paginator.paginate(spec, (page, order) -> books.search(term, page, order), BookDto::from);
```

- `Config` has the same options and defaults as the Spring one: `tiebreaker(...)` (default `"id"`),
  `noTiebreaker()`, `defaultSort(S)`, `defaultPageSize` (20), `maxPageSize` (100), `skipPropertyValidation()`, with
  the same validation and messages.
- `pageRequestOf(PageSpec)`: `PageSpec.pageIndex` stays **0-based**, so the page is `pageIndex + 1`. A null or
  negative index means page 1. Size clamping is as on Spring. Totals are requested.
- `<E> Order<E> orderOf(PageSpec)`: the resolved sort enum (or the default sort) in the requested direction,
  followed by each tiebreaker property not already present, in the same direction (as on Spring). An unknown
  `sortBy` throws `UnknownSortByValueException`.
- `pageDtoOf(Page<T>)` and `pageDtoOf(Page<E>, mapper)`: `PaginationDto.pageIndex = page() - 1` (0-based, as on
  Spring), plus size, totals, `hasNext` and `hasPrevious`. A page without totals (`hasTotals() == false`) throws
  `IllegalArgumentException`, because `PageDto` requires them. *(My call.)*
- `paginate(spec, BiFunction<PageRequest, Order<E>, Page<E>> query)` and an overload with a mapper. The query
  function takes both arguments because Jakarta Data keeps sorting separate from the page request.
- Property validation can't use Spring's `PropertyPath`, because this package is Spring-free. It walks dotted paths
  over declared fields or getters reflectively, through embeddables and single-valued associations by their
  declared type. A collection in the middle of a path is an error. Messages match the Spring ones.
- Same simple name as the Spring `Paginator`, in a different package. A mixed app imports whichever matches the
  repository it's paging; the guide warns about picking the wrong import. *(My call.)*
- Shared logic (sort-enum resolution, size clamping, config validation) may move into a helper both paginators use,
  **provided the Spring `Paginator`'s public API and behaviour don't change**.

### Spring Boot auto-configuration

- `org.jwcarman.jpa.spring.data.JakartaDataAutoConfiguration`, registered in the existing
  `AutoConfiguration.imports`.
- Conditions: `StatelessSession`, `SharedSessionCreator` and `jakarta.data.repository.Repository` on the classpath;
  a single `EntityManagerFactory` candidate; runs after Spring Boot's Hibernate JPA auto-configuration.
- Bean: `StatelessSession` from
  `SharedSessionCreator.createSharedStatelessSession(emf.unwrap(SessionFactory.class))`,
  `@ConditionalOnMissingBean`.
- **Check first:** whether Spring Boot 4.2 already provides a `StatelessSession` bean. If it does, drop this
  auto-configuration and document Boot's bean instead.

### Docs

- New guide `docs/guides/jakarta-data.md`, added to the mkdocs nav. It covers:
  - setup (dependencies, `hibernate-processor`)
  - a repository declaring `CrudRepository` + `SearchableRepository` + `entityClass()`
  - paging with the Jakarta Data `Paginator`
  - the transaction requirement
  - using both kinds of repository in one app (migrating one repository at a time; which `Paginator` to import)
  - what isn't supported: cursor paging, and auditing. Writes of an `AuditableEntity` through a Jakarta Data
    repository leave the audit fields null on insert and stale on update, so the guide says to write auditable
    entities through Spring Data. This goes in a warning box, not a footnote.
  - the "repository bean missing" symptom when `entityClass()` is forgotten, with the processor warning to look for
- README: mention the Jakarta Data path and its requirements.
- CHANGELOG entry.

## Tests

- Unit tests for the Jakarta Data `Paginator`, mirroring `PaginatorTest`: page conversion, clamping, order and
  tiebreakers, unknown sort, property validation, `pageDtoOf` including the missing-totals case.
- Integration tests with a Jakarta Data repository for the existing test entities. `hibernate-processor` runs on
  test sources so the repository implementation is generated:
  - search semantics on H2, mirroring the Spring `SearchableRepositoryTest` / `SearchableMatchModeTest` cases
  - the `DatabaseIT` matrix (PostgreSQL, MySQL, MariaDB, Oracle, CockroachDB) exercises the Jakarta Data search
    too, so both paths are proven against every supported database
- Auto-configuration test: the bean appears when the conditions hold, backs off for a user-defined bean, and is
  absent without `jakarta.data-api`.
- A mixed-use integration test: Spring Data repository scanning and generated Jakarta Data repositories in one
  Spring Boot context, one `JpaTransactionManager`. It covers a write through one kind being read through the other
  in the same transaction, and rollback undoing writes from both.
- A test proving a Spring Data app without `jakarta.data-api` is unaffected by the shipped metamodel.
- Auditing on the Jakarta Data path is asserted as it behaves today: null audit fields after an insert, and
  unchanged `modifiedDate`/`modifiedBy` after an update. If Spring or Hibernate change this, the test fails and the
  docs get revisited.
- Outside-a-transaction behaviour is asserted, so a change in Spring or Hibernate shows up.

## Left to the builder

- Exact Maven wiring for running `hibernate-processor` over main and test sources alongside Lombok, and the
  exclusions for generated sources.
- Whether to extract shared paginator logic, and how (within the constraint above).
- Exact names of the test entities and repositories, and how the integration tests are split.
- Javadoc wording, and the guide's structure.
