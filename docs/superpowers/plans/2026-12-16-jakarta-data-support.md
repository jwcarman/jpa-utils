# Jakarta Data Support Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give apps that use Hibernate-generated Jakarta Data repositories the same `@Searchable` search and
`PageSpec` → `PageDto` paging that Spring Data apps get, alongside (not instead of) the Spring Data path.

**Architecture:** A Spring-free `org.jwcarman.jpa.data` package holds a generic `SearchableRepository<E>` parent
interface (search as default methods over the repository's `StatelessSession`) and a Jakarta Data `Paginator`.
`org.jwcarman.jpa.spring.data` holds a Spring Boot auto-configuration exposing a transaction-bound
`StatelessSession`. The library build runs `hibernate-processor`, so the jar ships `BaseEntity`'s and
`AuditableEntity`'s static metamodel.

**Tech Stack:** Java 25, Hibernate ORM 7.4.17 (+ `hibernate-processor`), `jakarta.data-api` 1.0.1, Spring Framework
7.1, Spring Boot 4.2, JUnit 6, AssertJ, Testcontainers.

**Spec:** `docs/superpowers/specs/2026-12-16-jakarta-data-support-design.md` (read it; this plan argues from it).

## Global Constraints

- The Spring Data path's public API and behaviour do not change. Every existing test passes unchanged.
- `org.jwcarman.jpa.data.**` imports nothing from `org.springframework`.
- No `@SuppressWarnings`, no unchecked casts, no star imports, no fully-qualified type names in code
  (`~/CLAUDE.md`, `~/CLAUDE-java.md`).
- Tests: snake_case names, `@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)`, `@Nested` per
  behaviour axis, one throwing call per exception-assertion lambda.
- Every new source file carries the license header and passes Spotless (`./mvnw spotless:apply` before committing).
- `jakarta.data-api` and `hibernate-core` are **optional** dependencies.
- Supported Hibernate: 7.4.x minimum.
- Target version: 0.3.0 (the current `0.3.0-SNAPSHOT`).
- **Already checked:** Spring Boot 4.2 does not provide a `StatelessSession` bean. Its Hibernate, JPA and Data JPA
  autoconfigure sources never mention `StatelessSession` or `SharedSessionCreator`, so the auto-configuration in
  Task 2 is needed.
- **Deviation from the spec, deliberate:** the spec writes `SearchableRepository<E, K>`. `K` is never used by the
  interface (it doesn't extend `CrudRepository`), and an unused type parameter is a Sonar issue, so the interface
  is `SearchableRepository<E>`. Apps write `extends CrudRepository<Book, UUID>, SearchableRepository<Book>`.

## Review Focus

1. **A page past the end** (`PageRequest.ofPage(99)` on 12 rows) returns empty content, correct totals and
   `hasNext() == false`. It doesn't error. Test in Task 4.
2. **Search terms containing `%` and `_`** match literally on the Jakarta Data path, as on Spring. Tested against
   every database in Task 5, and on H2 in Task 4.
3. **An `Order` naming a property the entity doesn't have** fails with `IllegalArgumentException` naming the
   property, not a bare Hibernate exception or a `DataException`. Test in Task 4.
4. **A page fetched with `withoutTotal()`** gets passed to `Paginator.pageDtoOf`/`paginate`, which throws
   `IllegalArgumentException` saying totals are required. Test in Task 3.
5. **A null, empty or whitespace-only search term** returns every row, paged, as on Spring. Test in Task 4.

---

### Task 1: Build wiring and shipped metamodel

**Files:**
- Modify: `pom.xml`
- Create: `src/test/java/org/jwcarman/jpa/metamodel/ShippedMetamodelTest.java`
- Create: `src/test/java/org/jwcarman/jpa/metamodel/NoJakartaDataTest.java`

**Interfaces:**
- Produces: the jar contains `org.jwcarman.jpa.entity.BaseEntity_`, `org.jwcarman.jpa.entity._BaseEntity`,
  `org.jwcarman.jpa.spring.audit.AuditableEntity_` and `org.jwcarman.jpa.spring.audit._AuditableEntity`.
  `hibernate-processor` runs on test sources, so later tasks get generated `XxxRepository_` classes for test
  repositories.

- [ ] **Step 1: Write the failing test** `ShippedMetamodelTest`:
  - `ships_the_jpa_metamodel_for_base_entity`: `Class.forName("org.jwcarman.jpa.entity.BaseEntity_")` succeeds, and
    the class has `@StaticMetamodel(BaseEntity.class)`.
  - `ships_the_jakarta_data_metamodel_for_base_entity`: `Class.forName("org.jwcarman.jpa.entity._BaseEntity")`
    succeeds.
  - The same two tests for `AuditableEntity`.

- [ ] **Step 2: Run it to verify it fails**
  Run: `./mvnw -q test -Dtest=ShippedMetamodelTest`
  Expected: FAIL with `ClassNotFoundException: org.jwcarman.jpa.entity.BaseEntity_`.

- [ ] **Step 3: Wire the build** in `pom.xml`:
  - Property `jakarta.data.version` = `1.0.1`. Add `jakarta.data:jakarta.data-api` as `<optional>true</optional>`.
  - Change `org.hibernate.orm:hibernate-core` from `test` scope to `<optional>true</optional>` (compile).
  - Add `org.springframework:spring-orm` as optional if `./mvnw dependency:tree` shows it isn't already on the
    compile classpath via `spring-data-jpa`.
  - Add `jakarta.inject:jakarta.inject-api` 2.0.1 in **test** scope (the generated repositories import it).
  - Add `org.hibernate.orm:hibernate-processor` `${hibernate.version}` to `maven-compiler-plugin`'s
    `annotationProcessorPaths`, after Lombok.
  - Exclude generated metamodel classes (`**/*_.class`, `**/_*.class`) from JaCoCo, PIT (`excludedClasses`) and
    Sonar coverage (`sonar.coverage.exclusions`), and their sources from Javadoc (`sourceFileExcludes`). Generated
    sources land in `target/`, which Spotless and the license plugin don't check.

- [ ] **Step 4: Run it to verify it passes**
  Run: `./mvnw -q test -Dtest=ShippedMetamodelTest`
  Expected: PASS.

- [ ] **Step 5: Write `NoJakartaDataTest`**, tagged `@Tag("no-jakarta-data")`. It's a `@DataJpaTest` against H2
  reusing `org.jwcarman.jpa.spring.search.SpringBootConfig`, with these tests:
  - `jakarta_data_is_not_on_the_classpath`: `Class.forName("jakarta.data.metamodel.SortableAttribute")` throws
    `ClassNotFoundException`. This guards the test's own premise.
  - `spring_data_search_still_works`: saves a `Person`, `search("…", Pageable)` finds it.
  - `spring_data_auditing_still_works`: saves an auditable entity and checks `createdBy == "test"`.

  Wire the test into the build:
  - Exclude the `no-jakarta-data` tag from the default surefire run.
  - Add a second surefire execution `no-jakarta-data` that runs only that tag, with
    `<classpathDependencyExcludes>jakarta.data:jakarta.data-api</classpathDependencyExcludes>`.

- [ ] **Step 6: Run the full build**
  Run: `./mvnw -q verify`
  Expected: BUILD SUCCESS, with the `no-jakarta-data` execution reporting 3 tests run, 0 failures.
  **If `spring_data_search_still_works` or `spring_data_auditing_still_works` fails because `_BaseEntity` or
  `_AuditableEntity` gets loaded, stop.** Report the stack trace to James. The spec's fallback (ship only the JPA
  `X_` classes) needs his decision.

- [ ] **Step 7: Commit**
  ```bash
  git add pom.xml src/test/java/org/jwcarman/jpa/metamodel
  git commit -m "build: run hibernate-processor and ship the BaseEntity and AuditableEntity metamodel"
  ```

### Task 2: `StatelessSession` auto-configuration

**Files:**
- Create: `src/main/java/org/jwcarman/jpa/spring/data/JakartaDataAutoConfiguration.java`
- Modify: `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Test: `src/test/java/org/jwcarman/jpa/spring/data/JakartaDataAutoConfigurationTest.java`

**Interfaces:**
- Produces: a `StatelessSession` bean in any Spring Boot app with Hibernate, `spring-orm` and `jakarta.data-api` on
  the classpath. Later tasks rely on Spring Boot tests getting it automatically.
  - A `@DataJpaTest` doesn't run arbitrary auto-configurations. Those tests must add
    `@ImportAutoConfiguration(JakartaDataAutoConfiguration.class)`.
  - A `@DataJpaTest` also filters out generated `@Component` repositories. Those tests must
    `@Import(XxxRepository_.class)`.

- [ ] **Step 1: Write the failing tests.** Use `ApplicationContextRunner` with
  `AutoConfigurations.of(HibernateJpaAutoConfiguration.class, DataSourceAutoConfiguration.class,
  JakartaDataAutoConfiguration.class)` against H2.
  - `provides_a_stateless_session`: the context has exactly one `StatelessSession` bean.
  - `the_session_is_transaction_bound`: running `session.createSelectionQuery("select 1", Integer.class)` outside a
    transaction throws `HibernateException` with a message containing `transaction-synchronized`. Inside a
    `TransactionTemplate` it returns `1`.
  - `backs_off_when_the_app_defines_its_own`: with a user `StatelessSession` bean, that bean is the only one.
  - `backs_off_without_jakarta_data`: `.withClassLoader(new FilteredClassLoader("jakarta.data"))` gives no
    `StatelessSession` bean.
  - `backs_off_without_spring_orm_hibernate_support`: `new FilteredClassLoader(SharedSessionCreator.class)` gives no
    `StatelessSession` bean.

- [ ] **Step 2: Run them to verify they fail**
  Run: `./mvnw -q test -Dtest=JakartaDataAutoConfigurationTest`
  Expected: compilation failure, because `JakartaDataAutoConfiguration` doesn't exist yet.

- [ ] **Step 3: Implement `JakartaDataAutoConfiguration`**
  - Class annotations:
    - `@AutoConfiguration(afterName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration")`
    - `@ConditionalOnClass({StatelessSession.class, SharedSessionCreator.class, Repository.class})`, where
      `Repository` is `jakarta.data.repository.Repository`
    - `@ConditionalOnSingleCandidate(EntityManagerFactory.class)`
  - One method: `@Bean @ConditionalOnMissingBean public StatelessSession statelessSession(EntityManagerFactory emf)`
    returning `SharedSessionCreator.createSharedStatelessSession(emf.unwrap(SessionFactory.class))`.
  - Javadoc, as on `PagingWebAutoConfiguration`: why the bean exists, that repository calls need a transaction, and
    how to replace it.
  - Register the class in the `AutoConfiguration.imports` file.

- [ ] **Step 4: Run the tests to verify they pass**
  Run: `./mvnw -q test -Dtest=JakartaDataAutoConfigurationTest`
  Expected: PASS (5 tests).

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/java/org/jwcarman/jpa/spring/data src/main/resources/META-INF src/test/java/org/jwcarman/jpa/spring/data
  git commit -m "feat: auto-configure a transaction-bound StatelessSession for Jakarta Data repositories"
  ```

### Task 3: Jakarta Data `Paginator`

**Files:**
- Create: `src/main/java/org/jwcarman/jpa/data/page/Paginator.java`
- Create: `src/main/java/org/jwcarman/jpa/data/page/PropertyPaths.java` (package-private)
- Create: `src/main/java/org/jwcarman/jpa/data/page/package-info.java`
- Test: `src/test/java/org/jwcarman/jpa/data/page/PaginatorTest.java`
- Test: `src/test/java/org/jwcarman/jpa/data/page/PropertyPathsTest.java`

**Interfaces:**
- Consumes: `PageSpec`, `PageDto`, `PaginationDto`, `SortDirection`, `SortPropertyProvider` and
  `UnknownSortByValueException` from `org.jwcarman.jpa.pagination` (unchanged).
- Produces, in `org.jwcarman.jpa.data.page.Paginator` (final, immutable, thread-safe):
  - Constants:
    - `FIRST_PAGE = 1`. This is Jakarta Data's page number; `PageSpec` stays 0-based.
    - `MIN_PAGE_SIZE = 1`, `DEFAULT_PAGE_SIZE = 20`, `DEFAULT_MAX_PAGE_SIZE = 100`, `DEFAULT_TIEBREAKER = "id"`.
  - Factories:
    - `static <S extends Enum<S> & SortPropertyProvider> Paginator of(Class<?> entityType, Class<S> sortEnumClass)`
    - `static <S extends Enum<S> & SortPropertyProvider> Paginator of(Class<?> entityType, Class<S> sortEnumClass, Consumer<Config<S>> customizer)`
  - Conversions:
    - `PageRequest pageRequestOf(PageSpec spec)`
    - `<E> Order<E> orderOf(PageSpec spec)`
    - `<T> PageDto<T> pageDtoOf(Page<T> page)`
    - `<E, D> PageDto<D> pageDtoOf(Page<E> page, Function<? super E, ? extends D> mapper)`
  - Convenience:
    - `<E> PageDto<E> paginate(PageSpec spec, BiFunction<PageRequest, Order<E>, Page<E>> query)`
    - `<E, D> PageDto<D> paginate(PageSpec spec, BiFunction<PageRequest, Order<E>, Page<E>> query, Function<? super E, ? extends D> mapper)`
  - `public static final class Config<S extends Enum<S> & SortPropertyProvider>` has exactly the Spring `Config`'s
    methods and validation messages: `tiebreaker(String...)`, `noTiebreaker()`, `skipPropertyValidation()`,
    `defaultSort(S)`, `defaultPageSize(int)` and `maxPageSize(int)`.

The Spring `Paginator` is **not** refactored. The sort-enum resolution and config validation (~60 lines) are
duplicated on purpose: sharing them would need new public API in `org.jwcarman.jpa.pagination`, and the spec
forbids changing the Spring side.

- [ ] **Step 1: Write the failing tests.** Copy the Spring `PaginatorTest`'s `@Nested` structure and test names
  (Sorting, Tiebreaker, Default_sort, Page_number, Page_size, Config validation, Property validation). Use the same
  sort enum and entity fixtures, translated to Jakarta Data types:
  - Sorting:
    - `sorts_ascending_by_the_requested_property_then_the_id_tiebreaker`: `orderOf(spec("NAME", ASC))` equals
      `Order.by(Sort.asc("name"), Sort.asc("id"))`.
    - The descending variant equals `Order.by(Sort.desc("name"), Sort.desc("id"))`.
    - `sorts_by_the_tiebreaker_alone_when_no_sort_by_is_given`: equals `Order.by(Sort.asc("id"))`.
    - `rejects_an_unknown_sort_by_value`: throws `UnknownSortByValueException`.
  - Page_number:
    - `converts_the_zero_based_index_to_a_one_based_page`: `pageIndex 0 → page() == 1`, `pageIndex 2 → 3`.
    - `defaults_to_the_first_page_when_missing` and `clamps_a_negative_index_to_the_first_page`: `page() == 1`.
    - `requests_totals`: `requestTotal()` is true.
  - Page_size: `size 0 → 1`, `size 1000 → 100`, missing size → `20`. Same as Spring.
  - Page_dto:
    - `converts_back_to_a_zero_based_index`: a `PageRecord(PageRequest.ofPage(3).size(5), content, 12)` gives
      `PaginationDto(2, 5, 12, 3, false, true)`.
    - `maps_content`: with a mapper.
    - `rejects_a_page_without_totals` (Review Focus 4): a `PageRecord(req.withoutTotal(), content, -1, false)` to
      `pageDtoOf` throws `IllegalArgumentException` with a message containing `totals`. The same check applies
      through `paginate`.
  - Paginate: `passes_the_converted_request_and_order_to_the_query`. A capturing `BiFunction` sees
    `page() == 1`, `size() == 20` and `Order.by(Sort.asc("id"))`.
  - Property validation: the same cases and messages as Spring, e.g. a sort constant naming `rnak` throws
    `IllegalArgumentException` with the message
    `BadSort.RANK sorts by "rnak", which is not a property of <entity FQN> (use skipPropertyValidation() if the query sorts by something else)`.

  `PropertyPathsTest` covers:
  - `resolves_a_field`
  - `resolves_a_getter_only_property`
  - `walks_a_dotted_path_through_an_embeddable`
  - `walks_a_dotted_path_through_a_many_to_one`
  - `rejects_a_collection_in_the_middle_of_a_path`
  - `rejects_an_unknown_segment`
  - `finds_inherited_fields`: e.g. `id` and `version` from `BaseEntity`

- [ ] **Step 2: Run them to verify they fail**
  Run: `./mvnw -q test -Dtest='org.jwcarman.jpa.data.page.*Test'`
  Expected: compilation failure (`Paginator` doesn't exist yet).

- [ ] **Step 3: Implement `PropertyPaths.exists(Class<?> type, String dottedPath): boolean`.**
  - For each segment, find a declared field or a no-arg getter (`getX`/`isX`) on the type or its superclasses, and
    continue with that member's type.
  - A `Collection` or `Map` type with more segments left means `false`.

- [ ] **Step 4: Implement `Paginator`.**
  - `orderOf` builds a `List<Sort<? super E>>` and calls `Order.by(List)`. This avoids the generic-varargs overload.
  - `pageDtoOf` maps `page.content()`, because Jakarta Data 1.0's `Page` has no `map`.

- [ ] **Step 5: Run the tests to verify they pass**
  Run: `./mvnw -q test -Dtest='org.jwcarman.jpa.data.page.*Test'`
  Expected: PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add src/main/java/org/jwcarman/jpa/data/page src/test/java/org/jwcarman/jpa/data/page
  git commit -m "feat: Jakarta Data Paginator: PageSpec to PageRequest and Order, Page to PageDto"
  ```

### Task 4: Jakarta Data `SearchableRepository`

**Files:**
- Create: `src/main/java/org/jwcarman/jpa/data/search/SearchableRepository.java`
- Create: `src/main/java/org/jwcarman/jpa/data/search/SearchQuery.java` (package-private)
- Create: `src/main/java/org/jwcarman/jpa/data/search/package-info.java`
- Test fixtures in `src/test/java/org/jwcarman/jpa/data/search/`:
  - `Gadget.java`: `@Entity extends BaseEntity`, with fields:
    - `@Searchable String name` (CONTAINS)
    - `@Searchable(match = PREFIX) String brand`
    - `@Searchable(match = EXACT) String code`
    - `@Embedded Dimensions size`
  - `Dimensions.java`: `@Embeddable` record with `int width`.
  - `GadgetRepository.java`: `@Repository interface GadgetRepository extends CrudRepository<Gadget, UUID>, SearchableRepository<Gadget>`,
    with `default Class<Gadget> entityClass() { return Gadget.class; }`.
  - `DataSearchConfig.java`: `@SpringBootApplication` scoped to this package.
- Test: `src/test/java/org/jwcarman/jpa/data/search/SearchableRepositoryTest.java`
- Test: `src/test/java/org/jwcarman/jpa/data/search/SearchQueryTest.java`

**Interfaces:**
- Consumes: `Searchables.createSearchPredicate(String, Root<?>, CriteriaBuilder)` (unchanged); the
  `StatelessSession` bean from Task 2.
- Produces `org.jwcarman.jpa.data.search.SearchableRepository<E>` with:
  - `StatelessSession session();`
  - `Class<E> entityClass();`
  - `default Page<E> search(String searchTerm, PageRequest pageRequest, Order<E> order)`
  - `default Page<E> search(String searchTerm, PageRequest pageRequest)`
- `SearchQuery` (package-private) holds the work. Its single entry point is
  `static <E> Page<E> run(StatelessSession session, Class<E> type, String searchTerm, PageRequest pageRequest, Order<E> order)`.
  Both default methods delegate to it; the two-argument one passes an empty `Order`.

- [ ] **Step 1: Write the failing tests.** `SearchableRepositoryTest` is a `@SpringBootTest(classes = DataSearchConfig.class)`
  with `@Transactional` on the class. Each test seeds 12 gadgets through `GadgetRepository.insertAll`.
  - Generation and wiring:
    - `the_repository_is_generated_and_injected`: the injected `GadgetRepository`'s class name is
      `GadgetRepository_`.
  - Matching (mirror the Spring `SearchableMatchModeTest` cases):
    - contains on name
    - prefix on brand matches `"acm"` but not `"cme"`
    - exact on code is case-insensitive and does not match a prefix
    - a two-word term needs every word to match some field
  - Literals (Review Focus 2): `"50%"` matches only the name containing `50%`; `"a_b"` doesn't match `"axb"`.
  - Blank terms (Review Focus 5): parameterized over `null`, `""` and `"   "`, each returns all 12, with
    `totalElements() == 12`.
  - Paging:
    - `pages_with_totals`: `PageRequest.ofPage(2).size(5)` gives 5 items, `totalElements 12`, `totalPages 3`,
      `hasNext`, `hasPrevious`.
    - `a_page_past_the_end_is_empty` (Review Focus 1): `ofPage(99).size(5)` gives empty content,
      `totalElements 12` and `hasNext() == false`.
    - `skips_the_count_without_totals`: `ofPage(1).size(5).withoutTotal()` gives `hasTotals() == false`. A
      `StatementInspector` (as in the Spring `CapturingStatementInspector`) sees no `count(` statement.
  - Ordering:
    - `orders_by_the_given_order`: `Order.by(Sort.desc("name"))`.
    - `ignore_case_sorting_lowercases`: `Sort.ascIgnoreCase("name")` puts `"alpha"` before `"Beta"`.
    - `orders_by_a_dotted_path`: `Sort.asc("size.width")`.
    - `defaults_to_identifier_order`: the two-argument overload returns rows in ascending `id` order.
    - `rejects_an_unknown_sort_property` (Review Focus 3): `Sort.asc("nope")` throws `IllegalArgumentException` with
      a message containing `nope`.
  - Rejections:
    - `rejects_cursor_requests`: `PageRequest.afterCursor(Cursor.forKey("x"), 1, 5, true)` throws
      `IllegalArgumentException`.
  - Errors:
    - `wraps_persistence_errors`: a plain unit test in `SearchQueryTest`, not the Spring test. It calls
      `SearchQuery.run` with a Mockito `StatelessSession` whose `getCriteriaBuilder()` throws
      `new PersistenceException("boom")`. Expect `DataException` with cause message `boom`.
  - `@Nested class Outside_a_transaction`, annotated
    `@Transactional(propagation = Propagation.NOT_SUPPORTED) // asserts the no-transaction failure`:
    - `fails_fast`: `search("x", ofSize(1))` throws `HibernateException` with a message containing
      `transaction-synchronized`.

- [ ] **Step 2: Run them to verify they fail**
  Run: `./mvnw -q test -Dtest='org.jwcarman.jpa.data.search.*Test'`
  Expected: compilation failure (`SearchableRepository` doesn't exist yet, so `GadgetRepository_` isn't generated).

- [ ] **Step 3: Implement `SearchQuery.run` and `SearchableRepository`.**
  - Offset is `(page - 1) * size`, applied with `setFirstResult`/`setMaxResults`.
  - Count with the same predicate on a fresh root, only when `requestTotal()` is true.
  - Return `new PageRecord<>(pageRequest, content, total, moreResults)`. `moreResults` is computed from the total,
    or, without totals, by fetching `size + 1` rows and trimming the extra one.
  - An empty `Order` sorts by the identifier: `session.getFactory().getMetamodel().entity(type)` gives the id
    attribute's name.
  - Dotted paths walk `Path.get` segment by segment. `ignoreCase()` wraps the path in `cb.lower(path.as(String.class))`.
  - Rethrow `PersistenceException` as `DataException`. Let `IllegalArgumentException` from `Path.get` propagate,
    re-thrown with a message naming the property and the entity.
  - Javadoc on the interface covers:
    - the declaration pattern (`CrudRepository` plus `SearchableRepository<E>` plus the `entityClass()` one-liner)
    - why `entityClass()` must be a default method (otherwise Hibernate skips the whole repository, logging only a
      warning)
    - that calls need a transaction

- [ ] **Step 4: Run the tests to verify they pass**
  Run: `./mvnw -q test -Dtest='org.jwcarman.jpa.data.search.*Test'`
  Expected: PASS. Then run `./mvnw -q compile -Dmaven.compiler.showWarnings=true` and confirm no compiler warnings
  from `org.jwcarman.jpa.data`.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/java/org/jwcarman/jpa/data/search src/test/java/org/jwcarman/jpa/data/search
  git commit -m "feat: Jakarta Data SearchableRepository with @Searchable search over a StatelessSession"
  ```

### Task 5: Jakarta Data search across the database matrix

**Files:**
- Create: `src/test/java/org/jwcarman/jpa/integration/TestPersonDataRepository.java`
- Modify: `src/test/java/org/jwcarman/jpa/integration/DatabaseIT.java`

**Interfaces:**
- Consumes: `SearchableRepository<E>` (Task 4), the Jakarta Data `Paginator` (Task 3) and
  `JakartaDataAutoConfiguration` (Task 2).

- [ ] **Step 1: Add the repository** `TestPersonDataRepository extends CrudRepository<TestPerson, UUID>, SearchableRepository<TestPerson>`,
  with the `entityClass()` one-liner.

- [ ] **Step 2: Extend `DatabaseIT`**
  - Add `@ImportAutoConfiguration(JakartaDataAutoConfiguration.class)` and `@Import(TestPersonDataRepository_.class)`
    (see Task 2 for why both are needed).
  - Add a `@Nested class Jakarta_data` that reruns the existing search and paging assertions through
    `TestPersonDataRepository` and the Jakarta Data `Paginator`, against the same seeded rows:
    - the same terms and expected names as the Spring search tests, including the `test_user` / `test%user`
      wildcard cases
    - match modes
    - `paginate(...)` producing the same `PageDto` values as the Spring path for the same `PageSpec`

  The Spring tests stay exactly as they are. `DatabaseIT` is `@DataJpaTest` and so transactional, which the
  Jakarta Data repository needs.

- [ ] **Step 3: Run the matrix**
  Run: `./mvnw -q verify`. Failsafe runs the `*IT` classes with Testcontainers, so Docker must be running.
  Expected: every `*IT` passes on PostgreSQL, MySQL, MariaDB, Oracle and CockroachDB, including the
  `Jakarta_data` nested tests.

- [ ] **Step 4: Commit**
  ```bash
  git add src/test/java/org/jwcarman/jpa/integration
  git commit -m "test: run Jakarta Data search and paging against every supported database"
  ```

### Task 6: Mixed use and auditing behaviour

**Files:**
- Test fixtures in `src/test/java/org/jwcarman/jpa/data/mixed/`:
  - `Note.java`: `@Entity extends AuditableEntity`, with `String text`.
  - `NoteSpringRepository.java`: `JpaRepository<Note, UUID>`.
  - `NoteDataRepository.java`: Jakarta Data, `CrudRepository<Note, UUID>`.
  - `MixedConfig.java`: `@SpringBootApplication`, `@EnableJpaRepositories` on this package, `@EnableJpaAuditing`,
    and an `AuditorAware<String>` bean returning `"alice"`.
- Test: `src/test/java/org/jwcarman/jpa/data/mixed/MixedUseTest.java`

- [ ] **Step 1: Write the tests.** `@SpringBootTest(classes = MixedConfig.class)`. Use a `TransactionTemplate`
  where a test needs its own transaction boundaries.
  - `both_kinds_are_beans`: both repositories are injected, and the Jakarta one's class is `NoteDataRepository_`.
  - `spring_sees_a_jakarta_insert_in_the_same_transaction`
  - `jakarta_sees_a_flushed_spring_insert_in_the_same_transaction`: uses `saveAndFlush`.
  - `rollback_undoes_writes_from_both`: inserts through each kind inside one transaction, marks it rollback-only,
    and afterwards the count is unchanged.
  - `@Nested class Auditing`. These pin today's behaviour; the spec makes Jakarta Data auditing unsupported:
    - `fills_audit_fields_on_a_spring_save`: all four are non-null, and `createdBy` is `"alice"`.
    - `leaves_audit_fields_null_on_a_jakarta_insert`: all four are null.
    - `leaves_modified_fields_stale_on_a_jakarta_update`: create through Spring, then update through Jakarta Data
      in a later transaction. `modifiedDate` is unchanged.

- [ ] **Step 2: Run them**
  Run: `./mvnw -q test -Dtest=MixedUseTest`
  Expected: PASS. The behaviour already exists, so these tests document it rather than drive it. **If an
  `Auditing` test fails because audit fields *are* filled, stop and tell James:** the docs' warning would be wrong.

- [ ] **Step 3: Commit**
  ```bash
  git add src/test/java/org/jwcarman/jpa/data/mixed
  git commit -m "test: Spring Data and Jakarta Data repositories together, and auditing on the Jakarta path"
  ```

### Task 7: Documentation

**Files:**
- Create: `docs/guides/jakarta-data.md`
- Modify: `mkdocs.yml` (add the guide to `nav`, after the paging/search guides)
- Modify: `README.md`, `CHANGELOG.md`

- [ ] **Step 1: Write `docs/guides/jakarta-data.md`.** It covers, in this order:
  1. **When to use it.** The Jakarta Data path alongside the Spring Data path, and that both can be mixed.
  2. **Setup.**
     - Maven dependencies: `jakarta.data-api`, `jakarta.inject-api`.
     - `hibernate-processor` in `annotationProcessorPaths`, next to Lombok.
     - Minimum Hibernate 7.4.
     - The `StatelessSession` bean comes from auto-configuration.
  3. **A searchable repository.** The full declaration, including the `entityClass()` one-liner, with a
     `!!! warning` explaining the "bean of type … could not be found" symptom when it's missing. The processor
     warning to look for is `repository method cannot be implemented (skipping whole repository)`.
  4. **Paging.** `Paginator.of(...)` and `paginate(spec, (page, order) -> repo.search(term, page, order), mapper)`.
     `PageParams` works unchanged.
  5. **Transactions.** `!!! note`: calls outside a transaction fail with the exact Hibernate message. Service
     methods are `@Transactional` anyway.
  6. **Using both kinds of repository.** Migrating one repository at a time, and importing the right `Paginator`
     (`org.jwcarman.jpa.data.page` vs `org.jwcarman.jpa.spring.page`).
  7. **Not supported.** Cursor paging. A `!!! warning` on auditing: Jakarta Data writes leave `AuditableEntity`
     fields null on insert and stale on update, so write auditable entities through Spring Data.

- [ ] **Step 2: Update `README.md`** (one paragraph plus a link to the guide). Add a `CHANGELOG.md` entry under
  0.3.0 listing:
  - the Jakarta Data `SearchableRepository` and `Paginator`
  - the `StatelessSession` auto-configuration
  - the shipped metamodel
  - the new optional dependencies

- [ ] **Step 3: Verify the site builds**
  Run: `mkdocs build --strict`
  Expected: no warnings or broken links.

- [ ] **Step 4: Commit**
  ```bash
  git add docs/guides/jakarta-data.md mkdocs.yml README.md CHANGELOG.md
  git commit -m "docs: Jakarta Data guide, README and CHANGELOG"
  ```

### Final check

- [ ] Run `./mvnw -q verify` (unit tests, the `no-jakarta-data` execution and the `*IT` matrix). Everything passes,
  with no new compiler warnings.
- [ ] Run `./mvnw -Ppit verify`. In this project any surviving mutant fails the build, so add tests to kill
  survivors in the new code. Don't weaken PIT's configuration.
- [ ] Run `git diff main --stat -- src/main/java/org/jwcarman/jpa/spring` and confirm it shows only the new
  `spring/data` package. The existing Spring classes are untouched.
