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
package org.jwcarman.jpa.integration;

import org.jwcarman.jpa.pagination.SortPropertyProvider;

public enum TestPersonSort implements SortPropertyProvider {
  FIRST_NAME("firstName"),
  LAST_NAME("lastName"),
  EMAIL("email"),
  MANAGER("manager.lastName");

  private final String sortProperty;

  TestPersonSort(String sortProperty) {
    this.sortProperty = sortProperty;
  }

  @Override
  public String getSortProperty() {
    return sortProperty;
  }
}
