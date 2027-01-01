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

import static jakarta.data.Sort.asc;
import static jakarta.data.Sort.desc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.jwcarman.jpa.data.page.Paginator.DEFAULT_MAX_PAGE_SIZE;
import static org.jwcarman.jpa.data.page.Paginator.DEFAULT_PAGE_SIZE;
import static org.jwcarman.jpa.data.page.Paginator.FIRST_PAGE;

import jakarta.data.Order;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.page.impl.PageRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jwcarman.jpa.pagination.PageDto;
import org.jwcarman.jpa.pagination.PageSpec;
import org.jwcarman.jpa.pagination.PaginationDto;
import org.jwcarman.jpa.pagination.SortDirection;
import org.jwcarman.jpa.pagination.SortPropertyProvider;
import org.jwcarman.jpa.pagination.UnknownSortByValueException;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PaginatorTest {

  private static final Paginator DEFAULTS = Paginator.of(Person.class, PersonSort.class);

  private static PageSpec spec(
      Integer pageIndex, Integer pageSize, String sortBy, SortDirection sortDirection) {
    return new TestPageSpec(pageIndex, pageSize, sortBy, sortDirection);
  }

  @Nested
  class Sorting {

    @Test
    void sorts_ascending_by_the_requested_property_then_the_id_tiebreaker() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, "FIRST_NAME", SortDirection.ASC));

      assertThat(order.sorts()).containsExactly(asc("firstName"), asc("id"));
    }

    @Test
    void sorts_descending_by_the_requested_property_then_a_descending_tiebreaker() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, "LAST_NAME", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("id"));
    }

    @Test
    void sorts_ascending_when_no_direction_is_given() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, "FIRST_NAME", null));

      assertThat(order.sorts()).containsExactly(asc("firstName"), asc("id"));
    }

    @Test
    void sorts_by_the_tiebreaker_alone_when_no_sort_by_is_given() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, null, null));

      assertThat(order.sorts()).containsExactly(asc("id"));
    }

    @Test
    void sorts_by_the_tiebreaker_alone_in_the_requested_direction() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, null, SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("id"));
    }

    @Test
    void does_not_repeat_the_tiebreaker_when_the_request_sorts_by_it() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, "ID", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("id"));
    }

    @Test
    void rejects_an_unknown_sort_by_value() {
      PageSpec spec = spec(0, 10, "INVALID_FIELD", SortDirection.ASC);

      assertThatThrownBy(() -> DEFAULTS.orderOf(spec))
          .isInstanceOf(UnknownSortByValueException.class)
          .hasMessageContaining("INVALID_FIELD")
          .satisfies(
              e ->
                  assertThat(((UnknownSortByValueException) e).getExpectedValues())
                      .containsExactly("FIRST_NAME", "LAST_NAME", "ID"));
    }

    @Test
    void ignores_whitespace_around_sort_by() {
      Order<Object> order = DEFAULTS.orderOf(spec(0, 10, "  LAST_NAME ", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("id"));
    }

    @Test
    void treats_an_empty_sort_by_as_absent() {
      assertThat(DEFAULTS.orderOf(spec(0, 10, "", null)).sorts()).containsExactly(asc("id"));
    }

    @Test
    void treats_a_blank_sort_by_as_absent() {
      assertThat(DEFAULTS.orderOf(spec(0, 10, " \t ", null)).sorts()).containsExactly(asc("id"));
    }

    @Test
    void matches_sort_by_values_case_sensitively() {
      PageSpec spec = spec(0, 10, "first_name", SortDirection.ASC);

      assertThatThrownBy(() -> DEFAULTS.orderOf(spec))
          .isInstanceOf(UnknownSortByValueException.class);
    }
  }

  @Nested
  class Tiebreaker {

    @Test
    void uses_a_configured_property() {
      Paginator paginator =
          Paginator.of(Member.class, PersonSort.class, cfg -> cfg.tiebreaker("identityId"));

      Order<Object> order = paginator.orderOf(spec(0, 10, "FIRST_NAME", SortDirection.ASC));

      assertThat(order.sorts()).containsExactly(asc("firstName"), asc("identityId"));
    }

    @Test
    void uses_every_property_of_a_composite_tiebreaker_in_order() {
      Paginator paginator =
          Paginator.of(
              LineItem.class, PersonSort.class, cfg -> cfg.tiebreaker("orderId", "lineNo"));

      Order<Object> order = paginator.orderOf(spec(0, 10, "LAST_NAME", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("orderId"), desc("lineNo"));
    }

    @Test
    void skips_composite_properties_the_request_already_sorts_by() {
      Paginator paginator =
          Paginator.of(Person.class, PersonSort.class, cfg -> cfg.tiebreaker("lastName", "id"));

      Order<Object> order = paginator.orderOf(spec(0, 10, "LAST_NAME", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("id"));
    }

    @Test
    void can_be_disabled() {
      Paginator paginator =
          Paginator.of(Person.class, PersonSort.class, Paginator.Config::noTiebreaker);

      assertThat(paginator.orderOf(spec(0, 10, "FIRST_NAME", SortDirection.ASC)).sorts())
          .containsExactly(asc("firstName"));
      assertThat(paginator.orderOf(spec(0, 10, null, null)).sorts()).isEmpty();
    }

    @Test
    void rejects_an_empty_property_list() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, Paginator.Config::tiebreaker))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("noTiebreaker()");
    }

    @Test
    void rejects_a_blank_property() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.tiebreaker("id", " ")))
          .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejects_a_null_property() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.tiebreaker("id", null)))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Nested
  class Default_sort {

    private final Paginator paginator =
        Paginator.of(Person.class, PersonSort.class, cfg -> cfg.defaultSort(PersonSort.LAST_NAME));

    @Test
    void is_used_when_no_sort_by_is_given() {
      Order<Object> order = paginator.orderOf(spec(0, 10, null, null));

      assertThat(order.sorts()).containsExactly(asc("lastName"), asc("id"));
    }

    @Test
    void is_used_when_sort_by_is_blank() {
      Order<Object> order = paginator.orderOf(spec(0, 10, "  ", SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("id"));
    }

    @Test
    void follows_the_requested_direction() {
      Order<Object> order = paginator.orderOf(spec(0, 10, null, SortDirection.DESC));

      assertThat(order.sorts()).containsExactly(desc("lastName"), desc("id"));
    }

    @Test
    void is_overridden_by_an_explicit_sort_by() {
      Order<Object> order = paginator.orderOf(spec(0, 10, "FIRST_NAME", SortDirection.ASC));

      assertThat(order.sorts()).containsExactly(asc("firstName"), asc("id"));
    }

    @Test
    void is_not_a_fallback_for_an_unknown_sort_by() {
      PageSpec spec = spec(0, 10, "BOGUS", SortDirection.ASC);

      assertThatThrownBy(() -> paginator.orderOf(spec))
          .isInstanceOf(UnknownSortByValueException.class);
    }

    @Test
    void is_used_for_a_null_spec() {
      assertThat(paginator.orderOf(null).sorts()).containsExactly(asc("lastName"), asc("id"));
    }

    @Test
    void rejects_null() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.defaultSort(null)))
          .isInstanceOf(NullPointerException.class);
    }
  }

  @Nested
  class Page_number {

    @Test
    void defaults_to_the_first_page_when_missing() {
      assertThat(DEFAULTS.pageRequestOf(spec(null, 10, null, null)).page()).isEqualTo(FIRST_PAGE);
    }

    @Test
    void clamps_a_negative_index_to_the_first_page() {
      assertThat(DEFAULTS.pageRequestOf(spec(-5, 10, null, null)).page()).isEqualTo(FIRST_PAGE);
    }

    @Test
    void converts_the_zero_based_index_to_a_one_based_page() {
      PageRequest request = DEFAULTS.pageRequestOf(spec(3, 10, null, null));

      assertThat(request.page()).isEqualTo(4);
    }

    @Test
    void does_not_overflow_at_the_largest_index() {
      PageRequest request = DEFAULTS.pageRequestOf(spec(Integer.MAX_VALUE, 10, null, null));

      assertThat(request.page()).isEqualTo(Integer.MAX_VALUE + 1L);
    }

    @Test
    void requests_an_offset_page_with_totals() {
      PageRequest request = DEFAULTS.pageRequestOf(spec(0, 10, null, null));

      assertThat(request.mode()).isEqualTo(PageRequest.Mode.OFFSET);
      assertThat(request.requestTotal()).isTrue();
    }
  }

  @Nested
  class Page_size {

    @Test
    void defaults_when_missing() {
      assertThat(DEFAULTS.pageRequestOf(spec(0, null, null, null)).size())
          .isEqualTo(DEFAULT_PAGE_SIZE);
    }

    @Test
    void uses_a_configured_default_when_missing() {
      Paginator paginator =
          Paginator.of(Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(25));

      assertThat(paginator.pageRequestOf(spec(0, null, null, null)).size()).isEqualTo(25);
    }

    @Test
    void clamps_zero_to_one() {
      assertThat(DEFAULTS.pageRequestOf(spec(0, 0, null, null)).size()).isEqualTo(1);
    }

    @Test
    void clamps_a_negative_size_to_one() {
      assertThat(DEFAULTS.pageRequestOf(spec(0, -10, null, null)).size()).isEqualTo(1);
    }

    @Test
    void allows_exactly_the_maximum() {
      assertThat(DEFAULTS.pageRequestOf(spec(0, DEFAULT_MAX_PAGE_SIZE, null, null)).size())
          .isEqualTo(DEFAULT_MAX_PAGE_SIZE);
    }

    @Test
    void defaults_the_maximum_to_one_hundred() {
      assertThat(DEFAULT_MAX_PAGE_SIZE).isEqualTo(100);
      assertThat(DEFAULTS.pageRequestOf(spec(0, 101, null, null)).size()).isEqualTo(100);
    }

    @Test
    void allows_a_raised_maximum() {
      Paginator paginator =
          Paginator.of(Person.class, PersonSort.class, cfg -> cfg.maxPageSize(1000));

      assertThat(paginator.pageRequestOf(spec(0, 1000, null, null)).size()).isEqualTo(1000);
    }

    @Test
    void clamps_to_the_maximum() {
      assertThat(DEFAULTS.pageRequestOf(spec(0, Integer.MAX_VALUE, null, null)).size())
          .isEqualTo(DEFAULT_MAX_PAGE_SIZE);
    }

    @Test
    void clamps_to_a_configured_maximum() {
      Paginator paginator =
          Paginator.of(
              Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(10).maxPageSize(50));

      assertThat(paginator.pageRequestOf(spec(0, 51, null, null)).size()).isEqualTo(50);
    }

    @Test
    void rejects_a_default_below_one() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(0)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("defaultPageSize");
    }

    @Test
    void rejects_a_default_above_the_maximum() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.maxPageSize(10)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("defaultPageSize");
    }

    @Test
    void accepts_a_default_and_a_maximum_of_one() {
      Paginator paginator =
          Paginator.of(
              Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(1).maxPageSize(1));

      assertThat(paginator.pageRequestOf(spec(0, null, null, null)).size()).isEqualTo(1);
      assertThat(paginator.pageRequestOf(spec(0, 5, null, null)).size()).isEqualTo(1);
    }

    @Test
    void accepts_a_default_equal_to_the_maximum() {
      Paginator paginator =
          Paginator.of(
              Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(50).maxPageSize(50));

      assertThat(paginator.pageRequestOf(spec(0, null, null, null)).size()).isEqualTo(50);
    }

    @Test
    void rejects_a_maximum_below_one() {
      assertThatThrownBy(
              () -> Paginator.of(Person.class, PersonSort.class, cfg -> cfg.maxPageSize(0)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("maxPageSize");
    }
  }

  @Nested
  class Configuration {

    @Test
    void returns_itself_from_every_setting_for_chaining() {
      Paginator.of(
          Person.class,
          PersonSort.class,
          cfg ->
              assertThat(
                      List.of(
                          cfg.tiebreaker("id"),
                          cfg.noTiebreaker(),
                          cfg.skipPropertyValidation(),
                          cfg.defaultSort(PersonSort.LAST_NAME),
                          cfg.defaultPageSize(DEFAULT_PAGE_SIZE),
                          cfg.maxPageSize(DEFAULT_MAX_PAGE_SIZE)))
                  .allSatisfy(returned -> assertThat(returned).isSameAs(cfg)));
    }
  }

  @Nested
  class Null_spec {

    @Test
    void requests_the_first_page_with_the_default_size_and_the_tiebreaker() {
      PageRequest request = DEFAULTS.pageRequestOf(null);

      assertThat(request.page()).isEqualTo(FIRST_PAGE);
      assertThat(request.size()).isEqualTo(DEFAULT_PAGE_SIZE);
      assertThat(DEFAULTS.orderOf(null).sorts()).containsExactly(asc("id"));
    }

    @Test
    void uses_a_configured_default_size() {
      Paginator paginator =
          Paginator.of(Person.class, PersonSort.class, cfg -> cfg.defaultPageSize(7));

      assertThat(paginator.pageRequestOf(null).size()).isEqualTo(7);
    }
  }

  @Nested
  class Creation {

    @Test
    void rejects_a_null_entity_type() {
      assertThatThrownBy(() -> Paginator.of(null, PersonSort.class))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("entityType");
    }

    @Test
    void rejects_a_null_sort_enum_class() {
      assertThatThrownBy(() -> Paginator.<PersonSort>of(Person.class, null))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("sortEnumClass");
    }

    @Test
    void rejects_a_null_customizer() {
      assertThatThrownBy(() -> Paginator.of(Person.class, PersonSort.class, null))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("customizer");
    }
  }

  @Nested
  class Property_validation {

    @Test
    void accepts_properties_inherited_from_a_superclass() {
      Paginator paginator = Paginator.of(Member.class, PersonSort.class);

      assertThat(paginator.orderOf(spec(0, 10, "LAST_NAME", null)).sorts())
          .containsExactly(asc("lastName"), asc("id"));
    }

    @Test
    void accepts_nested_property_paths() {
      Paginator paginator = Paginator.of(Customer.class, CustomerSort.class);

      assertThat(paginator.orderOf(spec(0, 10, "CITY", null)).sorts())
          .containsExactly(asc("address.city"), asc("id"));
    }

    @Test
    void rejects_a_sort_property_the_entity_does_not_have() {
      assertThatThrownBy(() -> Paginator.of(Person.class, TypoSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("TypoSort.LAST_NAME sorts by \"lastNmae\"")
          .hasMessageContaining(Person.class.getName())
          .hasMessageContaining("skipPropertyValidation()")
          .hasNoCause();
    }

    @Test
    void reports_a_camel_case_typo_as_written() {
      assertThatThrownBy(() -> Paginator.of(Person.class, CamelTypoSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageStartingWith(
              "CamelTypoSort.LAST_NAME sorts by \"lastNameX\", which is not a property of")
          .hasNoCause();
    }

    @Test
    void checks_every_constant_not_just_the_requested_one() {
      assertThatThrownBy(() -> Paginator.of(Person.class, MostlyGoodSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("MostlyGoodSort.EMAIL sorts by \"email\"")
          .hasMessageNotContaining("FIRST_NAME")
          .hasMessageNotContaining("LAST_NAME");
    }

    @Test
    void rejects_a_nested_path_that_does_not_resolve() {
      assertThatThrownBy(() -> Paginator.of(Customer.class, BadNestedSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("address.zip");
    }

    @Test
    void rejects_a_tiebreaker_the_entity_does_not_have() {
      assertThatThrownBy(
              () ->
                  Paginator.of(Person.class, PersonSort.class, cfg -> cfg.tiebreaker("identityId")))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("tiebreaker \"identityId\"")
          .hasMessageContaining(Person.class.getName());
    }

    @Test
    void rejects_the_default_id_tiebreaker_when_the_entity_has_no_id() {
      assertThatThrownBy(() -> Paginator.of(NoIdView.class, NoIdSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("tiebreaker \"id\"");
    }

    @Test
    void rejects_a_null_sort_property() {
      assertThatThrownBy(() -> Paginator.of(Person.class, NullSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("NullSort.NOTHING has no sort property");
    }

    @Test
    void rejects_a_blank_sort_property() {
      assertThatThrownBy(() -> Paginator.of(Person.class, BlankSort.class))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("BlankSort.NOTHING has no sort property");
    }

    @Test
    void can_be_skipped_for_queries_that_sort_by_columns() {
      Paginator paginator =
          Paginator.of(
              Person.class,
              TypoSort.class,
              cfg -> cfg.tiebreaker("person_id").skipPropertyValidation());

      assertThat(paginator.orderOf(spec(0, 10, "LAST_NAME", null)).sorts())
          .containsExactly(asc("lastNmae"), asc("person_id"));
    }
  }

  @Nested
  class Page_dto_conversion {
    @Test
    void converts_an_empty_page() {
      Page<String> page = new PageRecord<>(PageRequest.ofSize(10), List.of(), 0);

      PageDto<String> dto = DEFAULTS.pageDtoOf(page);

      assertThat(dto.data()).isEmpty();
      assertThat(dto.pagination()).isEqualTo(new PaginationDto(0, 10, 0, 0, false, false));
    }

    @Test
    void converts_content_and_pagination_back_to_a_zero_based_index() {
      Page<String> page =
          new PageRecord<>(PageRequest.ofPage(2).size(3), List.of("d", "e", "f"), 8);

      PageDto<String> dto = DEFAULTS.pageDtoOf(page);

      assertThat(dto.data()).containsExactly("d", "e", "f");
      assertThat(dto.pagination()).isEqualTo(new PaginationDto(1, 3, 8, 3, true, true));
    }

    @Test
    void converts_the_last_page() {
      Page<String> page = new PageRecord<>(PageRequest.ofPage(3).size(5), List.of("k", "l"), 12);

      assertThat(DEFAULTS.pageDtoOf(page).pagination())
          .isEqualTo(new PaginationDto(2, 5, 12, 3, false, true));
    }

    @Test
    void maps_each_element() {
      Page<String> page = new PageRecord<>(PageRequest.ofSize(2), List.of("one", "three"), 5);

      PageDto<Integer> dto = DEFAULTS.pageDtoOf(page, String::length);

      assertThat(dto.data()).containsExactly(3, 5);
      assertThat(dto.pagination()).isEqualTo(new PaginationDto(0, 2, 5, 3, true, false));
    }

    @Test
    void rejects_a_page_without_totals() {
      Page<String> page = withoutTotals();

      assertThatThrownBy(() -> DEFAULTS.pageDtoOf(page))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("totals");
    }

    @Test
    void rejects_a_mapped_page_without_totals() {
      Page<String> page = withoutTotals();

      assertThatThrownBy(() -> DEFAULTS.pageDtoOf(page, String::length))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("totals");
    }

    @Test
    void rejects_a_null_page() {
      assertThatThrownBy(() -> DEFAULTS.pageDtoOf(null))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("page");
    }

    @Test
    void rejects_a_null_mapper() {
      Page<String> page = new PageRecord<>(PageRequest.ofSize(2), List.of(), 0);

      assertThatThrownBy(() -> DEFAULTS.pageDtoOf(page, null))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("mapper");
    }

    private Page<String> withoutTotals() {
      return new PageRecord<>(PageRequest.ofSize(2).withoutTotal(), List.of("a"), -1, false);
    }
  }

  @Nested
  class Paginate {

    @Test
    void passes_the_converted_request_and_order_to_the_query() {
      List<PageRequest> requests = new ArrayList<>();
      List<Order<String>> orders = new ArrayList<>();

      DEFAULTS.paginate(
          spec(2, 5, "LAST_NAME", SortDirection.DESC),
          (PageRequest request, Order<String> order) -> {
            requests.add(request);
            orders.add(order);
            return page(request, List.of(), 0);
          });

      assertThat(requests).containsExactly(PageRequest.ofPage(3).size(5));
      assertThat(orders).containsExactly(Order.by(desc("lastName"), desc("id")));
    }

    @Test
    void converts_the_query_result() {
      PageDto<String> dto =
          DEFAULTS.paginate(
              spec(0, 2, null, null), (request, order) -> page(request, List.of("a", "b"), 3));

      assertThat(dto.data()).containsExactly("a", "b");
      assertThat(dto.pagination().totalPageCount()).isEqualTo(2L);
    }

    @Test
    void infers_the_entity_type_from_a_method_reference_mapper() {
      PageDto<String> dto =
          DEFAULTS.paginate(
              spec(0, 2, null, null),
              (request, order) -> people(request, order),
              PaginatorTest::nameOf);

      assertThat(dto.data()).containsExactly("Ada");
    }

    @Test
    void does_not_run_the_query_for_an_unknown_sort_by() {
      List<PageRequest> received = new ArrayList<>();
      PageSpec spec = spec(0, 2, "BOGUS", null);

      assertThatThrownBy(
              () ->
                  DEFAULTS.<String>paginate(
                      spec,
                      (request, order) -> {
                        received.add(request);
                        return page(request, List.of(), 0);
                      }))
          .isInstanceOf(UnknownSortByValueException.class);
      assertThat(received).isEmpty();
    }

    @Test
    void rejects_a_null_query() {
      PageSpec spec = spec(0, 2, null, null);

      assertThatThrownBy(() -> DEFAULTS.paginate(spec, null))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("query");
      assertThatThrownBy(() -> DEFAULTS.paginate(spec, null, String::valueOf))
          .isInstanceOf(NullPointerException.class)
          .hasMessageContaining("query");
    }

    private static <T> Page<T> page(PageRequest request, List<T> content, long total) {
      return new PageRecord<>(request, content, total);
    }

    /** Takes the entity's own order type, as a repository method does. */
    private static Page<Person> people(PageRequest request, Order<Person> order) {
      assertThat(order.sorts()).isNotEmpty();
      Person ada = new Person();
      ada.firstName = "Ada";
      return page(request, List.of(ada), 1);
    }
  }

  private static String nameOf(Person person) {
    return person.firstName;
  }

  enum PersonSort implements SortPropertyProvider {
    FIRST_NAME("firstName"),
    LAST_NAME("lastName"),
    ID("id");

    private final String sortProperty;

    PersonSort(String sortProperty) {
      this.sortProperty = sortProperty;
    }

    @Override
    public String getSortProperty() {
      return sortProperty;
    }
  }

  // Model types for property-path validation. Their fields exist so the paths have something to
  // resolve to (inherited, nested and missing ones), like a JPA entity's fields.

  static class Person {
    UUID id;
    String firstName;
    String lastName;
  }

  static class Member extends Person {
    UUID identityId;
  }

  static class LineItem extends Person {
    UUID orderId;
    int lineNo;
  }

  static class Address {
    String city;
  }

  static class Customer {
    UUID id;
    Address address;
  }

  static class NoIdView {
    String name;
  }

  enum CustomerSort implements SortPropertyProvider {
    CITY;

    @Override
    public String getSortProperty() {
      return "address.city";
    }
  }

  enum BadNestedSort implements SortPropertyProvider {
    ZIP;

    @Override
    public String getSortProperty() {
      return "address.zip";
    }
  }

  enum MostlyGoodSort implements SortPropertyProvider {
    FIRST_NAME("firstName"),
    LAST_NAME("lastName"),
    EMAIL("email");

    private final String sortProperty;

    MostlyGoodSort(String sortProperty) {
      this.sortProperty = sortProperty;
    }

    @Override
    public String getSortProperty() {
      return sortProperty;
    }
  }

  enum CamelTypoSort implements SortPropertyProvider {
    LAST_NAME;

    @Override
    public String getSortProperty() {
      return "lastNameX";
    }
  }

  enum TypoSort implements SortPropertyProvider {
    LAST_NAME;

    @Override
    public String getSortProperty() {
      return "lastNmae";
    }
  }

  enum NoIdSort implements SortPropertyProvider {
    NAME;

    @Override
    public String getSortProperty() {
      return "name";
    }
  }

  enum NullSort implements SortPropertyProvider {
    NOTHING;

    @Override
    public String getSortProperty() {
      return null;
    }
  }

  enum BlankSort implements SortPropertyProvider {
    NOTHING;

    @Override
    public String getSortProperty() {
      return " ";
    }
  }

  record TestPageSpec(
      Integer pageIndex, Integer pageSize, String sortBy, SortDirection sortDirection)
      implements PageSpec {}
}
