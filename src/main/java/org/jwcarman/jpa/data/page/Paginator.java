/*
 * Copyright © 2025 James Carman
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jwcarman.jpa.data.page;

import jakarta.data.Direction;
import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jwcarman.jpa.pagination.PageDto;
import org.jwcarman.jpa.pagination.PageSpec;
import org.jwcarman.jpa.pagination.PaginationDto;
import org.jwcarman.jpa.pagination.SortDirection;
import org.jwcarman.jpa.pagination.SortPropertyProvider;
import org.jwcarman.jpa.pagination.UnknownSortByValueException;

/**
 * Converts framework-agnostic {@link PageSpec} requests into Jakarta Data {@link PageRequest}s and
 * {@link Order}s, and Jakarta Data {@link Page}s back into framework-agnostic {@link PageDto}s.
 *
 * <p>This is the Jakarta Data counterpart of {@code org.jwcarman.jpa.spring.page.Paginator}: the
 * same settings, and the same {@code PageDto} for the same {@code PageSpec}.
 *
 * <p>A paginator is configured once, for one entity type and sort enum, and reused. It is immutable
 * and thread-safe, so the usual home for one is a {@code static final} constant in the service that
 * pages:
 *
 * <pre>{@code
 * private static final Paginator PAGINATOR = Paginator.of(Person.class, PersonSort.class, cfg -> cfg
 *         .defaultSort(PersonSort.LAST_NAME)
 *         .defaultPageSize(25));
 *
 * public PageDto<PersonDto> search(String term, PageSpec spec) {
 *     return PAGINATOR.paginate(
 *             spec, (page, order) -> repository.search(term, page, order), PersonDto::of);
 * }
 * }</pre>
 *
 * <h2>Page numbers</h2>
 *
 * <p>{@link PageSpec#pageIndex()} and {@link PaginationDto#pageIndex()} count from 0; Jakarta Data
 * counts pages from 1. The paginator converts in both directions, so clients only see the 0-based
 * index.
 *
 * <h2>Stable ordering</h2>
 *
 * <p>SQL only orders rows whose sort values differ; rows that tie may come back in any order, and
 * each page is a separate query, so tied rows can repeat on one page and vanish from another. To
 * prevent that, every {@code Order} ends with a <em>tiebreaker</em>: one or more unique properties,
 * sorted in the request's direction, appended after the requested sort (and used alone when nothing
 * else is sorted). The default tiebreaker is {@code "id"}, the identifier of {@link
 * org.jwcarman.jpa.entity.BaseEntity}. Entities whose unique property is named differently
 * configure it with {@link Config#tiebreaker(String...)}; {@link Config#noTiebreaker()} opts out.
 *
 * <h2>Property validation</h2>
 *
 * <p>When a paginator is built, every sort enum constant's {@linkplain
 * SortPropertyProvider#getSortProperty() property} and every tiebreaker property is checked against
 * the entity type's fields and getters. A dotted path may go through embeddables and single-valued
 * associations, not through collections. A typo or a missing property therefore fails when the
 * paginator is created (typically at class initialization or in the first test), not on every
 * request. Queries that sort by something other than entity properties, such as native queries
 * sorting by column names, opt out with {@link Config#skipPropertyValidation()}.
 *
 * <h2>Sort resolution</h2>
 *
 * <ol>
 *   <li>{@link PageSpec#sortBy()} given: the matching enum constant, or {@link
 *       UnknownSortByValueException} if none matches. Surrounding whitespace is ignored; matching
 *       is case-sensitive.
 *   <li>{@code sortBy} absent or blank, and a {@linkplain Config#defaultSort(Enum) default sort}
 *       configured: the default.
 *   <li>Otherwise only the tiebreaker (or an empty order, when the tiebreaker is disabled).
 * </ol>
 *
 * <p>The requested {@link PageSpec#sortDirection()} (ascending when absent) applies to the sort
 * property and to the tiebreaker alike, so a descending list breaks its ties descending too:
 * reversing a list reverses all of it.
 *
 * <h2>Paging defaults</h2>
 *
 * <ul>
 *   <li>Missing or negative page index: the first page
 *   <li>Missing page size: the configured default ({@value #DEFAULT_PAGE_SIZE} unless changed)
 *   <li>Requested page sizes are clamped to {@value #MIN_PAGE_SIZE}..maximum ({@value
 *       #DEFAULT_MAX_PAGE_SIZE} unless changed)
 *   <li>A {@code null} spec is treated as a spec with every value missing
 * </ul>
 */
public final class Paginator {

  // ------------------------------ FIELDS ------------------------------

  /** The number of the first page, as Jakarta Data counts them. */
  public static final int FIRST_PAGE = 1;

  /** The smallest page size a request can produce. */
  public static final int MIN_PAGE_SIZE = 1;

  /** The page size used when a request does not specify one, unless configured otherwise. */
  public static final int DEFAULT_PAGE_SIZE = 20;

  /** The largest page size a request can produce, unless configured otherwise. */
  public static final int DEFAULT_MAX_PAGE_SIZE = 100;

  /** The tiebreaker property used unless configured otherwise: {@code BaseEntity}'s identifier. */
  public static final String DEFAULT_TIEBREAKER = "id";

  private final Function<String, SortPropertyProvider> sortResolver;
  private final SortPropertyProvider defaultSort;
  private final List<String> tiebreaker;
  private final int defaultPageSize;
  private final int maxPageSize;

  // -------------------------- STATIC METHODS --------------------------

  /**
   * Creates a paginator for the given entity type and sort enum with the default settings: {@code
   * "id"} tiebreaker, no default sort, page size {@value #DEFAULT_PAGE_SIZE}, maximum page size
   * {@value #DEFAULT_MAX_PAGE_SIZE}.
   *
   * @param entityType the entity the paged queries return; sort and tiebreaker properties are
   *     validated against it
   * @param sortEnumClass the enum whose constant names are the accepted {@code sortBy} values
   * @param <S> the sort enum type
   * @return the paginator
   * @throws IllegalArgumentException if a sort or tiebreaker property is not a property of {@code
   *     entityType}
   */
  public static <S extends Enum<S> & SortPropertyProvider> Paginator of(
      Class<?> entityType, Class<S> sortEnumClass) {
    return of(entityType, sortEnumClass, cfg -> {});
  }

  /**
   * Creates a paginator for the given entity type and sort enum, customizing the default settings.
   *
   * <pre>{@code
   * Paginator.of(MemberDirectoryEntry.class, MemberSort.class, cfg -> cfg
   *         .tiebreaker("identityId")
   *         .defaultSort(MemberSort.NAME)
   *         .defaultPageSize(25)
   *         .maxPageSize(100));
   * }</pre>
   *
   * @param entityType the entity the paged queries return; sort and tiebreaker properties are
   *     validated against it unless {@link Config#skipPropertyValidation()} is set
   * @param sortEnumClass the enum whose constant names are the accepted {@code sortBy} values
   * @param customizer adjusts the settings
   * @param <S> the sort enum type
   * @return the paginator
   * @throws IllegalArgumentException if the resulting settings are inconsistent, or a sort or
   *     tiebreaker property is not a property of {@code entityType}
   */
  public static <S extends Enum<S> & SortPropertyProvider> Paginator of(
      Class<?> entityType, Class<S> sortEnumClass, Consumer<Config<S>> customizer) {
    Objects.requireNonNull(entityType, "entityType must not be null");
    Objects.requireNonNull(sortEnumClass, "sortEnumClass must not be null");
    Objects.requireNonNull(customizer, "customizer must not be null");
    final Config<S> config = new Config<>();
    customizer.accept(config);
    config.validate();
    if (config.validateProperties) {
      validateProperties(entityType, sortEnumClass, config.tiebreaker);
    }
    return new Paginator(sortBy -> resolveSortEnum(sortBy, sortEnumClass), config);
  }

  private static <S extends Enum<S> & SortPropertyProvider> void validateProperties(
      Class<?> entityType, Class<S> sortEnumClass, List<String> tiebreaker) {
    for (S constant : sortEnumClass.getEnumConstants()) {
      final String property = constant.getSortProperty();
      if (property == null || property.isBlank()) {
        throw new IllegalArgumentException(
            String.format(
                "%s.%s has no sort property", sortEnumClass.getSimpleName(), constant.name()));
      }
      requireProperty(
          entityType,
          property,
          () ->
              String.format(
                  "%s.%s sorts by \"%s\"",
                  sortEnumClass.getSimpleName(), constant.name(), property));
    }
    for (String property : tiebreaker) {
      requireProperty(entityType, property, () -> String.format("tiebreaker \"%s\"", property));
    }
  }

  private static void requireProperty(
      Class<?> entityType, String property, Supplier<String> subject) {
    if (!PropertyPaths.exists(entityType, property)) {
      throw new IllegalArgumentException(
          String.format(
              "%s, which is not a property of %s (use skipPropertyValidation() if the query sorts by something else)",
              subject.get(), entityType.getName()));
    }
  }

  private static <S extends Enum<S> & SortPropertyProvider> S resolveSortEnum(
      String sortBy, Class<S> sortEnumClass) {
    try {
      return Enum.valueOf(sortEnumClass, sortBy);
    } catch (IllegalArgumentException _) {
      final String[] expectedValues =
          Arrays.stream(sortEnumClass.getEnumConstants()).map(Enum::name).toArray(String[]::new);
      throw new UnknownSortByValueException(sortBy, expectedValues);
    }
  }

  private static Direction directionOf(SortDirection sortDirection) {
    return sortDirection == SortDirection.DESC ? Direction.DESC : Direction.ASC;
  }

  // --------------------------- CONSTRUCTORS ---------------------------

  private Paginator(Function<String, SortPropertyProvider> sortResolver, Config<?> config) {
    this.sortResolver = sortResolver;
    this.defaultSort = config.defaultSort;
    this.tiebreaker = config.tiebreaker;
    this.defaultPageSize = config.defaultPageSize;
    this.maxPageSize = config.maxPageSize;
  }

  // -------------------------- OTHER METHODS --------------------------

  /**
   * Converts a page request into a Jakarta Data {@link PageRequest} that asks for totals. Jakarta
   * Data keeps sorting separate: see {@link #orderOf(PageSpec)}.
   *
   * @param spec the requested page; may be {@code null}
   * @return the page request
   */
  public PageRequest pageRequestOf(PageSpec spec) {
    final Optional<PageSpec> requested = Optional.ofNullable(spec);
    final long page =
        requested
            .map(PageSpec::pageIndex)
            .map(index -> Math.max(0L, index) + FIRST_PAGE)
            .orElse((long) FIRST_PAGE);
    final int size =
        requested
            .map(PageSpec::pageSize)
            .map(value -> Math.clamp(value, MIN_PAGE_SIZE, maxPageSize))
            .orElse(defaultPageSize);
    return PageRequest.ofPage(page, size, true);
  }

  /**
   * Converts a page request's sorting into a Jakarta Data {@link Order}.
   *
   * @param spec the requested page; may be {@code null}
   * @param <E> the entity type of the query that takes the order
   * @return the order, always ending with the tiebreaker unless it is disabled
   * @throws UnknownSortByValueException if {@code spec.sortBy()} names no constant of the sort enum
   */
  public <E> Order<E> orderOf(PageSpec spec) {
    final Optional<PageSpec> requested = Optional.ofNullable(spec);
    final Direction direction = directionOf(requested.map(PageSpec::sortDirection).orElse(null));
    final List<String> properties = new ArrayList<>();
    requested
        .map(PageSpec::sortBy)
        .map(String::strip)
        .filter(value -> !value.isEmpty())
        .map(sortResolver)
        .or(() -> Optional.ofNullable(defaultSort))
        .map(SortPropertyProvider::getSortProperty)
        .ifPresent(properties::add);
    properties.addAll(tiebreaker);
    final List<Sort<? super E>> sorts = new ArrayList<>();
    for (String property : new LinkedHashSet<>(properties)) {
      sorts.add(Sort.of(property, direction, false));
    }
    return Order.by(sorts);
  }

  /**
   * Converts a Jakarta Data {@link Page} into a {@link PageDto}.
   *
   * @param page the page; it must have totals
   * @param <T> the element type
   * @return the page DTO
   * @throws IllegalArgumentException if the page was requested without totals, which a {@code
   *     PageDto} needs
   */
  public <T> PageDto<T> pageDtoOf(Page<T> page) {
    Objects.requireNonNull(page, "page must not be null");
    return new PageDto<>(page.content(), paginationOf(page));
  }

  /**
   * Converts a Jakarta Data {@link Page} into a {@link PageDto}, mapping each element.
   *
   * @param page the page; it must have totals
   * @param mapper converts each element, typically entity to DTO
   * @param <E> the page's element type
   * @param <D> the DTO's element type
   * @return the page DTO
   * @throws IllegalArgumentException if the page was requested without totals, which a {@code
   *     PageDto} needs
   */
  public <E, D> PageDto<D> pageDtoOf(Page<E> page, Function<? super E, ? extends D> mapper) {
    Objects.requireNonNull(page, "page must not be null");
    Objects.requireNonNull(mapper, "mapper must not be null");
    return new PageDto<>(page.stream().<D>map(mapper).toList(), paginationOf(page));
  }

  /**
   * Runs a paged query for a request and converts the result into a {@link PageDto}.
   *
   * <pre>{@code
   * PAGINATOR.paginate(spec, repository::findAll);
   * }</pre>
   *
   * @param spec the requested page; may be {@code null}
   * @param query runs the query for the {@link PageRequest} and {@link Order} built from {@code
   *     spec}
   * @param <E> the element type
   * @return the page DTO
   * @throws UnknownSortByValueException if {@code spec.sortBy()} names no constant of the sort enum
   * @throws IllegalArgumentException if the query returns a page without totals
   */
  public <E> PageDto<E> paginate(PageSpec spec, BiFunction<PageRequest, Order<E>, Page<E>> query) {
    Objects.requireNonNull(query, "query must not be null");
    return pageDtoOf(query.apply(pageRequestOf(spec), orderOf(spec)));
  }

  /**
   * Runs a paged query for a request and converts the result into a {@link PageDto}, mapping each
   * element.
   *
   * <pre>{@code
   * PAGINATOR.paginate(spec, (page, order) -> repository.search(term, page, order), PersonDto::of);
   * }</pre>
   *
   * <p>The compiler takes the entity type from the mapper, because {@code Order} is typed by it.
   * Pass a method reference, or a lambda that declares its parameter: {@code (Person p) -> ...}.
   *
   * @param spec the requested page; may be {@code null}
   * @param query runs the query for the {@link PageRequest} and {@link Order} built from {@code
   *     spec}
   * @param mapper converts each element, typically entity to DTO
   * @param <E> the query's element type
   * @param <D> the DTO's element type
   * @return the page DTO
   * @throws UnknownSortByValueException if {@code spec.sortBy()} names no constant of the sort enum
   * @throws IllegalArgumentException if the query returns a page without totals
   */
  public <E, D> PageDto<D> paginate(
      PageSpec spec,
      BiFunction<PageRequest, Order<E>, Page<E>> query,
      Function<? super E, ? extends D> mapper) {
    Objects.requireNonNull(query, "query must not be null");
    return pageDtoOf(query.apply(pageRequestOf(spec), orderOf(spec)), mapper);
  }

  private static PaginationDto paginationOf(Page<?> page) {
    if (!page.hasTotals()) {
      throw new IllegalArgumentException(
          "page has no totals, which a PageDto needs; request it with PageRequest.withTotal()");
    }
    return new PaginationDto(
        Math.toIntExact(page.pageRequest().page() - FIRST_PAGE),
        page.pageRequest().size(),
        page.totalElements(),
        page.totalPages(),
        page.hasNext(),
        page.hasPrevious());
  }

  // -------------------------- INNER CLASSES --------------------------

  /**
   * Settings for a {@link Paginator}, adjusted by the customizer passed to {@link
   * Paginator#of(Class, Class, Consumer)}. Each method returns this config for chaining; the
   * settings are validated together when the paginator is built.
   *
   * @param <S> the sort enum type
   */
  public static final class Config<S extends Enum<S> & SortPropertyProvider> {

    private SortPropertyProvider defaultSort;
    private List<String> tiebreaker = List.of(DEFAULT_TIEBREAKER);
    private int defaultPageSize = DEFAULT_PAGE_SIZE;
    private int maxPageSize = DEFAULT_MAX_PAGE_SIZE;
    private boolean validateProperties = true;

    private Config() {}

    /**
     * Sets the unique property (or properties, for a composite key) appended as the final sort
     * order, in the request's direction. Defaults to {@value Paginator#DEFAULT_TIEBREAKER}. The
     * properties together must be unique, or ties remain.
     *
     * @param properties JPA property paths, e.g. {@code "identityId"} or {@code "order.id",
     *     "lineNo"}
     * @return this config
     * @throws IllegalArgumentException if no property is given or any is blank
     */
    public Config<S> tiebreaker(String... properties) {
      Objects.requireNonNull(properties, "properties must not be null");
      if (properties.length == 0) {
        throw new IllegalArgumentException(
            "tiebreaker requires at least one property; use noTiebreaker() to disable it");
      }
      for (String property : properties) {
        if (property == null || property.isBlank()) {
          throw new IllegalArgumentException("tiebreaker properties must not be blank");
        }
      }
      this.tiebreaker = List.of(properties);
      return this;
    }

    /**
     * Disables the tiebreaker. Pages are then only stable when the requested sort is unique on its
     * own.
     *
     * @return this config
     */
    public Config<S> noTiebreaker() {
      this.tiebreaker = List.of();
      return this;
    }

    /**
     * Skips checking the sort and tiebreaker properties against the entity type. Use it only when
     * the paged query does not sort by entity properties, e.g. a native query whose sort keys are
     * column names.
     *
     * @return this config
     */
    public Config<S> skipPropertyValidation() {
      this.validateProperties = false;
      return this;
    }

    /**
     * Sets the sort used when a request has no (or a blank) {@code sortBy}. The request's direction
     * still applies.
     *
     * @param defaultSort the default sort
     * @return this config
     */
    public Config<S> defaultSort(S defaultSort) {
      this.defaultSort = Objects.requireNonNull(defaultSort, "defaultSort must not be null");
      return this;
    }

    /**
     * Sets the page size used when a request has none. Defaults to {@value
     * Paginator#DEFAULT_PAGE_SIZE}.
     *
     * @param defaultPageSize the default page size; between {@value Paginator#MIN_PAGE_SIZE} and
     *     the maximum
     * @return this config
     */
    public Config<S> defaultPageSize(int defaultPageSize) {
      this.defaultPageSize = defaultPageSize;
      return this;
    }

    /**
     * Sets the largest page size a request can produce. Defaults to {@value
     * Paginator#DEFAULT_MAX_PAGE_SIZE}.
     *
     * @param maxPageSize the maximum page size; at least the default page size
     * @return this config
     */
    public Config<S> maxPageSize(int maxPageSize) {
      this.maxPageSize = maxPageSize;
      return this;
    }

    private void validate() {
      if (maxPageSize < MIN_PAGE_SIZE) {
        throw new IllegalArgumentException(
            "maxPageSize must be at least " + MIN_PAGE_SIZE + " but was " + maxPageSize);
      }
      if (defaultPageSize < MIN_PAGE_SIZE || defaultPageSize > maxPageSize) {
        throw new IllegalArgumentException(
            "defaultPageSize must be between "
                + MIN_PAGE_SIZE
                + " and maxPageSize ("
                + maxPageSize
                + ") but was "
                + defaultPageSize);
      }
    }
  }
}
