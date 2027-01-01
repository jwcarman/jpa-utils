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

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

/** Checks dotted property paths against a class's fields and getters. */
final class PropertyPaths {

  private PropertyPaths() {}

  /**
   * Whether a dotted path names a property reachable from a type, through embeddables and
   * single-valued associations. Nothing inside a JDK type counts as a property, so a path through a
   * collection or into a basic value does not exist.
   */
  static boolean exists(Class<?> type, String path) {
    Optional<Class<?>> current = Optional.of(type);
    for (String segment : path.split("\\.", -1)) {
      current = current.flatMap(owner -> typeOf(owner, segment));
    }
    return current.isPresent();
  }

  private static Optional<Class<?>> typeOf(Class<?> owner, String property) {
    return Stream.<Class<?>>iterate(owner, PropertyPaths::mayHaveProperties, Class::getSuperclass)
        .flatMap(declaring -> typesIn(declaring, property))
        .findFirst();
  }

  private static boolean mayHaveProperties(Class<?> type) {
    return type != null && !type.getName().startsWith("java.");
  }

  private static Stream<Class<?>> typesIn(Class<?> declaring, String property) {
    final Stream<Class<?>> fields =
        Arrays.stream(declaring.getDeclaredFields())
            .filter(field -> field.getName().equals(property))
            .map(field -> field.getType());
    final Stream<Class<?>> getters =
        Arrays.stream(declaring.getDeclaredMethods())
            .filter(method -> method.getParameterCount() == 0)
            .filter(method -> method.getReturnType() != void.class)
            .filter(method -> isGetterFor(method.getName(), property))
            .map(method -> method.getReturnType());
    return Stream.concat(fields, getters);
  }

  private static boolean isGetterFor(String methodName, String property) {
    return Stream.of("get", "is")
        .filter(methodName::startsWith)
        .map(prefix -> methodName.substring(prefix.length()))
        .filter(name -> !name.isEmpty() && Character.isUpperCase(name.charAt(0)))
        .anyMatch(name -> decapitalize(name).equals(property));
  }

  /** The JavaBeans rule: {@code "Name"} is {@code "name"}, but {@code "URL"} stays as it is. */
  private static String decapitalize(String name) {
    final boolean acronym = name.length() > 1 && Character.isUpperCase(name.charAt(1));
    return acronym ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
  }
}
