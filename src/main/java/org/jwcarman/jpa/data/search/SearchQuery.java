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
package org.jwcarman.jpa.data.search;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.exceptions.DataException;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import jakarta.data.page.impl.PageRecord;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.PluralJoin;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.metamodel.PluralAttribute;
import java.util.List;
import org.hibernate.StatelessSession;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.hibernate.query.criteria.JpaOrder;
import org.jwcarman.jpa.search.Searchables;

/** The paged query behind {@link SearchableRepository}. */
record SearchQuery<E>(StatelessSession session, Class<E> type, String searchTerm, Order<E> order) {

  private static final long NO_TOTAL = -1;

  Page<E> page(PageRequest pageRequest) {
    final int offset = offsetOf(pageRequest);
    try {
      return pageRequest.requestTotal()
          ? pageWithTotal(pageRequest, offset)
          : pageWithoutTotal(pageRequest, offset);
    } catch (PersistenceException e) {
      throw new DataException(e.getMessage(), e);
    }
  }

  private static int offsetOf(PageRequest pageRequest) {
    if (pageRequest.mode() != PageRequest.Mode.OFFSET) {
      throw new IllegalArgumentException(
          "search pages by offset; cursor requests aren't supported");
    }
    try {
      return Math.toIntExact(Math.multiplyExact(pageRequest.page() - 1, pageRequest.size()));
    } catch (ArithmeticException _) {
      throw new IllegalArgumentException(
          String.format(
              "page %d of size %d starts past the last row a query can skip to",
              pageRequest.page(), pageRequest.size()));
    }
  }

  private Page<E> pageWithTotal(PageRequest pageRequest, int offset) {
    final List<E> content = fetch(offset, pageRequest.size());
    final long total = count();
    final boolean hasNext = (long) offset + pageRequest.size() < total;
    return new PageRecord<>(pageRequest, content, total, hasNext);
  }

  /** Reads one row more than the page holds, to learn whether there is a next page. */
  private Page<E> pageWithoutTotal(PageRequest pageRequest, int offset) {
    final int size = pageRequest.size();
    final List<E> rows = fetch(offset, (int) Math.min(size + 1L, Integer.MAX_VALUE));
    final List<E> content = rows.stream().limit(size).toList();
    return new PageRecord<>(pageRequest, content, NO_TOTAL, rows.size() > size);
  }

  private List<E> fetch(int offset, int limit) {
    final HibernateCriteriaBuilder builder = session.getCriteriaBuilder();
    final CriteriaQuery<E> query = builder.createQuery(type);
    final Root<E> root = query.from(type);
    query.where(Searchables.createSearchPredicate(searchTerm, root, builder));
    query.orderBy(ordersFor(root, builder));
    return session
        .createSelectionQuery(query)
        .setFirstResult(offset)
        .setMaxResults(limit)
        .getResultList();
  }

  private long count() {
    final HibernateCriteriaBuilder builder = session.getCriteriaBuilder();
    final CriteriaQuery<Long> query = builder.createQuery(Long.class);
    final Root<E> root = query.from(type);
    query.select(builder.count(root));
    query.where(Searchables.createSearchPredicate(searchTerm, root, builder));
    return session.createSelectionQuery(query).getSingleResult();
  }

  private JpaOrder[] ordersFor(Root<E> root, HibernateCriteriaBuilder builder) {
    if (order.sorts().isEmpty()) {
      return new JpaOrder[] {builder.asc(builder.id(root))};
    }
    return order.sorts().stream()
        .map(sort -> orderFor(sort, root, builder))
        .toArray(JpaOrder[]::new);
  }

  private JpaOrder orderFor(Sort<?> sort, Root<E> root, HibernateCriteriaBuilder builder) {
    final Expression<?> key;
    try {
      key = sortKey(sort, root, builder);
    } catch (IllegalArgumentException | PersistenceException e) {
      // Hibernate throws the first for a missing attribute, the second for joining a basic value.
      throw new IllegalArgumentException(
          String.format(
              "can't sort by \"%s\", which is not a property of %s",
              sort.property(), type.getName()),
          e);
    }
    return sort.isAscending() ? builder.asc(key) : builder.desc(key);
  }

  private static Expression<?> sortKey(
      Sort<?> sort, Root<?> root, HibernateCriteriaBuilder builder) {
    final List<String> segments = List.of(sort.property().split("\\.", -1));
    From<?, ?> owner = root;
    for (String segment : segments.subList(0, segments.size() - 1)) {
      owner = leftJoin(owner, segment);
    }
    final Path<?> property = owner.get(segments.getLast());
    if (property.getModel() instanceof PluralAttribute) {
      throw new IllegalArgumentException("a collection has no order");
    }
    return sort.ignoreCase() && property.getJavaType() == String.class
        ? builder.lower(owner.<String>get(segments.getLast()))
        : property;
  }

  /**
   * Joins explicitly, because {@code get} would inner join an association and so drop the rows that
   * don't have one.
   */
  private static From<?, ?> leftJoin(From<?, ?> owner, String attribute) {
    for (Join<?, ?> join : owner.getJoins()) {
      if (join.getAttribute().getName().equals(attribute)) {
        return join;
      }
    }
    final Join<?, ?> join = owner.join(attribute, JoinType.LEFT);
    if (join instanceof PluralJoin) {
      throw new IllegalArgumentException("a collection would repeat rows");
    }
    return join;
  }
}
