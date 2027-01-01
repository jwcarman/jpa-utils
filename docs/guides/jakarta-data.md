# Jakarta Data

[Jakarta Data](https://jakarta.ee/specifications/data/) is the standard repository API. Hibernate implements it at
compile time: you declare an interface, and `hibernate-processor` generates the class. jpa-utils adds the same
`@Searchable` search and stable paging to those repositories that it adds to Spring Data's.

This is an addition, not a replacement. The Spring Data classes haven't changed, and one application can
[use both](#using-both-kinds-of-repository).

## Setup

You need Hibernate 7.4 or later. In a Spring Boot application that already uses jpa-utils, add two dependencies.
The generated classes use `@Inject`, so they need the second one:

```xml
<dependency>
    <groupId>jakarta.data</groupId>
    <artifactId>jakarta.data-api</artifactId>
    <version>1.0.1</version>
</dependency>
<dependency>
    <groupId>jakarta.inject</groupId>
    <artifactId>jakarta.inject-api</artifactId>
    <version>2.0.1</version>
</dependency>
```

Then run `hibernate-processor` with the compiler, next to Lombok if you use it:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-compiler-plugin</artifactId>
    <configuration>
        <annotationProcessorPaths>
            <path>
                <groupId>org.projectlombok</groupId>
                <artifactId>lombok</artifactId>
                <version>${lombok.version}</version>
            </path>
            <path>
                <groupId>org.hibernate.orm</groupId>
                <artifactId>hibernate-processor</artifactId>
                <version>${hibernate.version}</version>
            </path>
        </annotationProcessorPaths>
    </configuration>
</plugin>
```

Generated repositories run on a Hibernate `StatelessSession`. jpa-utils auto-configures one that joins the current
Spring transaction. To use your own, define a `StatelessSession` bean.

## A searchable repository

Extend a Jakarta Data repository type and `SearchableRepository`, and say which entity it searches:

```java
import jakarta.data.repository.CrudRepository;
import jakarta.data.repository.Repository;
import org.jwcarman.jpa.data.search.SearchableRepository;

@Repository
public interface BookRepository extends CrudRepository<Book, UUID>, SearchableRepository<Book> {

    @Override
    default Class<Book> entityClass() {
        return Book.class;
    }
}
```

Inject `BookRepository` as usual; the generated `BookRepository_` is a Spring component. A search matches exactly
what it matches on Spring Data: see [Search](search.md).

!!! warning "Don't leave out `entityClass()`"
    Hibernate can't generate that method, so it skips the whole repository. The build still succeeds, and the
    application then fails to start with "a bean of type 'BookRepository' that could not be found". Look for this
    warning in the compiler output:

    ```
    repository method cannot be implemented (skipping whole repository)
    ```

## Paging

Use the `Paginator` in `org.jwcarman.jpa.data.page`. It has the same settings as the
[Spring Data one](paging.md), and it returns the same `PageDto` for the same `PageSpec`. Jakarta Data passes the page
and the order separately, so the query takes two arguments:

```java
import org.jwcarman.jpa.data.page.Paginator;

@Service
@RequiredArgsConstructor
public class BookService {

    private static final Paginator BOOKS = Paginator.of(Book.class, BookSort.class);

    private final BookRepository books;

    @Transactional(readOnly = true)
    public PageDto<BookDto> search(String term, PageSpec spec) {
        return BOOKS.paginate(
                spec, (page, order) -> books.search(term, page, order), BookDto::from);
    }
}
```

The compiler learns the entity type from the mapper, so pass a method reference or a lambda that declares its
parameter: `(Book book) -> ...`.

Controllers don't change: [`PageParams`](web.md) is a `PageSpec`. Page indexes still start at 0 for your clients,
though Jakarta Data counts pages from 1.

If you call `search` without a `Paginator`, end the `Order` with a unique property yourself. An empty order, or
`search(term, pageRequest)`, sorts by the identifier. A `PageRequest` made `withoutTotal()` skips the count query, but
`PageDto` needs totals, so the paginator rejects such a page.

## Transactions

!!! note "Every call needs a transaction"
    Spring Data starts a transaction for you when there is none. Jakarta Data repositories don't. Without one,
    a call throws a `DataException`:

    ```
    Could not obtain transaction-synchronized StatelessSession for current thread
    ```

    Put `@Transactional` on the service method that calls the repository.

A `StatelessSession` also has no persistence context. Changing a loaded entity saves nothing until you call `update`,
and lazy associations don't load on access.

## Using both kinds of repository

Spring Data and Jakarta Data repositories can serve the same application, the same entity and the same transaction;
a rollback undoes the writes of both. You can move one repository at a time.

- **Flush before you switch.** A Spring Data `save` may wait in the persistence context until commit, where a Jakarta
  Data query can't see it. Call `saveAndFlush`, or `flush()` first.
- **The persistence context isn't updated.** An entity already loaded through Spring Data keeps its old values after a
  Jakarta Data `update` in the same transaction.
- **Check the import.** Both sides have a `Paginator` and a `SearchableRepository`:

| | Spring Data | Jakarta Data |
|---|---|---|
| `Paginator` | `org.jwcarman.jpa.spring.page` | `org.jwcarman.jpa.data.page` |
| `SearchableRepository` | `org.jwcarman.jpa.spring.search` | `org.jwcarman.jpa.data.search` |

## Not supported

!!! warning "Auditing"
    Jakarta Data writes don't fill the fields of `AuditableEntity`. An insert leaves the created and modified fields
    null, and an update leaves the modified fields as they were. Nothing fails, so the gap is easy to miss. Write
    auditable entities through Spring Data; reading them through Jakarta Data is fine.

**Cursor paging.** `search` pages by offset, and throws an `IllegalArgumentException` for a cursor request.
