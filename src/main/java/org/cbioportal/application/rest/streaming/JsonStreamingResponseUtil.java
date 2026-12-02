package org.cbioportal.application.rest.streaming;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SequenceWriter;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

public final class JsonStreamingResponseUtil {

  public static final String TOTAL_COUNT_HEADER = "total-count";
  public static final String SAMPLE_COUNT_HEADER = "sample-count";
  private static final int STREAM_BUFFER_SIZE = 65536;

  private JsonStreamingResponseUtil() {}

  public static <D, R> ResponseEntity<StreamingResponseBody> streamArray(
      ObjectMapper objectMapper,
      Supplier<Stream<D>> domainStreamSupplier,
      Function<D, R> toDtoMapper,
      HttpHeaders headers) {
    return streamArray(objectMapper, null, domainStreamSupplier, toDtoMapper, headers);
  }

  public static <D, R> ResponseEntity<StreamingResponseBody> streamArray(
      ObjectMapper objectMapper,
      Class<R> dtoClass,
      Supplier<Stream<D>> domainStreamSupplier,
      Function<D, R> toDtoMapper,
      HttpHeaders headers) {
    ObjectWriter writer =
        dtoClass != null ? objectMapper.writerFor(dtoClass) : objectMapper.writer();
    StreamingResponseBody body =
        outputStream -> {
          BufferedOutputStream bufferedOut =
              new BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE);
          try (Stream<D> domainStream = domainStreamSupplier.get();
              SequenceWriter sequenceWriter = writer.writeValuesAsArray(bufferedOut)) {
            Iterator<D> iterator = domainStream.iterator();
            while (iterator.hasNext()) {
              sequenceWriter.write(toDtoMapper.apply(iterator.next()));
            }
            sequenceWriter.flush();
          }
          bufferedOut.flush();
        };

    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON);
    if (headers != null && !headers.isEmpty()) {
      builder.headers(headers);
    }
    return builder.body(body);
  }

  @FunctionalInterface
  public interface JsonElementWriter<D> {
    void write(JsonGenerator gen, D element) throws IOException;
  }

  public static <D> ResponseEntity<StreamingResponseBody> streamArrayWithWriter(
      ObjectMapper objectMapper,
      Supplier<Stream<D>> domainStreamSupplier,
      JsonElementWriter<D> elementWriter,
      HttpHeaders headers) {
    StreamingResponseBody body =
        outputStream -> {
          BufferedOutputStream bufferedOut =
              new BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE);
          try (Stream<D> domainStream = domainStreamSupplier.get();
              JsonGenerator gen = objectMapper.getFactory().createGenerator(bufferedOut)) {
            gen.writeStartArray();
            Iterator<D> iterator = domainStream.iterator();
            while (iterator.hasNext()) {
              elementWriter.write(gen, iterator.next());
            }
            gen.writeEndArray();
            gen.flush();
          }
          bufferedOut.flush();
        };

    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON);
    if (headers != null && !headers.isEmpty()) {
      builder.headers(headers);
    }
    return builder.body(body);
  }

  public static <R> ResponseEntity<StreamingResponseBody> streamCollection(
      ObjectMapper objectMapper, Iterable<R> items, HttpHeaders headers) {
    return streamCollection(objectMapper, null, items, headers);
  }

  public static <R> ResponseEntity<StreamingResponseBody> streamCollection(
      ObjectMapper objectMapper, Class<R> dtoClass, Iterable<R> items, HttpHeaders headers) {
    ObjectWriter writer =
        dtoClass != null ? objectMapper.writerFor(dtoClass) : objectMapper.writer();
    StreamingResponseBody body =
        outputStream -> {
          BufferedOutputStream bufferedOut =
              new BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE);
          try (SequenceWriter sequenceWriter = writer.writeValuesAsArray(bufferedOut)) {
            for (R item : items) {
              sequenceWriter.write(item);
            }
            sequenceWriter.flush();
          }
          bufferedOut.flush();
        };

    ResponseEntity.BodyBuilder builder =
        ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON);
    if (headers != null && !headers.isEmpty()) {
      builder.headers(headers);
    }
    return builder.body(body);
  }
}
