package io.github.docweavekit.apibridge;

import static io.github.docweavekit.apibridge.ApiException.Kind.*;

import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.stream.*;

/** Configure before iterating. One buffered page per iterator. */
public final class Pages {
  private final Request template;
  private final PaginationStrategy strategy;
  private String total, records;
  private long maxPages = 10000, maxRecords = Long.MAX_VALUE;
  private Predicate<Object> stop = p -> false;

  Pages(Request request, PaginationStrategy strategy) {
    if (!request.method.equals("GET") || request.body != null)
      throw new IllegalArgumentException("Pagination requires a bodyless GET");
    this.template = copy(request);
    this.strategy = strategy;
    records = request.extract;
  }

  private static Request copy(Request r) {
    Request result = r.client.get(r.path);
    result.query.addAll(r.query);
    result.headers.putAll(r.headers);
    result.success = r.success;
    result.extract = null;
    result.total = r.total;
    result.read = r.read;
    result.anonymous = r.anonymous;
    result.cancellation = r.cancellation;
    return result;
  }

  public Pages size(String param, int size) {
    if (size <= 0) throw new IllegalArgumentException();
    template.query(param, size);
    return this;
  }

  public Pages records(String path) {
    records = path;
    return this;
  }

  public Pages total(String path) {
    total = path;
    return this;
  }

  public Pages stopWhen(Predicate<Object> stop) {
    this.stop = stop;
    return this;
  }

  public Pages limits(long pages, long rows) {
    if (pages < 1 || rows < 1) throw new IllegalArgumentException();
    maxPages = pages;
    maxRecords = rows;
    return this;
  }

  public <T> Iterable<T> items(Class<T> type) {
    return () -> new Cursor<>(type);
  }

  public <T> Stream<T> stream(Class<T> type) {
    Cursor<T> cursor = new Cursor<>(type);
    return StreamSupport.stream(
            Spliterators.spliteratorUnknownSize(cursor, Spliterator.ORDERED), false)
        .onClose(cursor::close);
  }

  public <T> void batches(Class<T> type, int size, Consumer<List<T>> consumer) {
    if (size < 1) throw new IllegalArgumentException();
    List<T> batch = new ArrayList<>();
    for (T item : items(type)) {
      batch.add(item);
      if (batch.size() == size) {
        consumer.accept(batch);
        batch = new ArrayList<>();
      }
    }
    if (!batch.isEmpty()) consumer.accept(batch);
  }

  private final class Cursor<T> implements Iterator<T> {
    private final Class<T> type;
    private final Set<String> visited = new HashSet<>();
    private long page, count;
    private boolean done;
    private Object previous;
    private Iterator<T> current = Collections.emptyIterator();

    Cursor(Class<T> type) {
      this.type = type;
    }

    void close() {
      done = true;
      previous = null;
      current = Collections.emptyIterator();
      visited.clear();
    }

    public boolean hasNext() {
      if (current.hasNext()) return true;
      if (done) return false;
      Request next = strategy.page(copy(template), page, count, previous);
      if (next == null) {
        close();
        return false;
      }
      if (next.client != template.client
          || !next.method.equals("GET")
          || !visited.add(next.uri().toASCIIString())
          || page >= maxPages) throw new ApiException(PAGING, "page", 0, null);
      Object tree = next.as(Object.class);
      if (tree == null) {
        close();
        return false;
      }
      try {
        Object rows = records == null ? tree : JsonPath.get(tree, records);
        if (!(rows instanceof List)) throw new ApiException(PAGING, "page", 0, null);
        if (((List<?>) rows).isEmpty()) {
          close();
          return false;
        }
        if (previous != null
            && rows.equals(records == null ? previous : JsonPath.get(previous, records)))
          throw new ApiException(PAGING, "page", 0, null);
        List<?> list = (List<?>) rows;
        int take = (int) Math.min(maxRecords - count, list.size());
        List<T> mapped = template.client.codec().convert(list.subList(0, take), TypeRef.list(type));
        count += take;
        page++;
        previous = tree;
        current = mapped.iterator();
        done =
            count >= maxRecords
                || stop.test(tree)
                || (total != null
                    && count >= Long.parseLong(String.valueOf(JsonPath.get(tree, total))));
        return current.hasNext();
      } catch (NoSuchElementException e) {
        throw new ApiException(MISSING_PATH, "page", 0, e);
      } catch (IOException | IllegalArgumentException e) {
        throw new ApiException(JSON, "page", 0, e);
      }
    }

    public T next() {
      if (!hasNext()) throw new NoSuchElementException();
      return current.next();
    }
  }
}
