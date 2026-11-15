package io.github.opendonationassistant.donaton;

import static org.instancio.Select.field;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.github.opendonationassistant.commons.Amount;
import io.github.opendonationassistant.donaton.repository.DonatonData;
import io.github.opendonationassistant.donaton.repository.DonatonDataRepository;
import io.github.opendonationassistant.donaton.repository.DonatonLink;
import io.github.opendonationassistant.donaton.repository.DonatonLinkRepository;
import io.github.opendonationassistant.events.payments.PaymentEvent;
import io.github.opendonationassistant.events.widget.Widget;
import io.github.opendonationassistant.events.widget.WidgetCommandSender;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.instancio.Instancio;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class DonatonLogicTest {

  private static final String DONATON_ID = "donaton-id";
  private static final String RECIPIENT_ID = "testuser";
  private static final String PAYMENT_ID = "payment-id";
  private static final Instant END_DATE = Instant.parse("2022-01-01T00:00:00Z");
  private static final Instant EXTENDED_END_DATE = Instant.parse(
    "2022-01-01T00:10:00Z"
  );

  private final DonatonDataRepository repository = mock(
    DonatonDataRepository.class
  );
  private final DonatonLinkRepository linkRepository = mock(
    DonatonLinkRepository.class
  );
  private final WidgetCommandSender commandSender = mock(
    WidgetCommandSender.class
  );

  private DonatonData data(Map<String, BigDecimal> rates, boolean enabled) {
    return new DonatonData(DONATON_ID, RECIPIENT_ID, END_DATE, rates, enabled);
  }

  private Donaton enabledDonaton() {
    return new Donaton(
      data(Map.of("RUB", BigDecimal.valueOf(10)), true),
      repository,
      linkRepository,
      commandSender
    );
  }

  private BigDecimal rateFor(String unit, int amount) {
    var donaton = enabledDonaton();
    donaton.update(
      new Widget.WidgetConfig(
        List.of(
          new Widget.WidgetProperty(
            "price",
            "",
            "",
            Map.of("unit", unit, "price", amount)
          )
        )
      )
    );
    var captor = ArgumentCaptor.forClass(DonatonData.class);
    verify(repository).update(captor.capture());
    return Objects.requireNonNull(
      captor.getValue().secondsPerDonation().get("RUB")
    );
  }

  @Test
  public void shouldExtendEndDateByRateTimesAmount() {
    var donaton = enabledDonaton();

    donaton.handleChange(new Amount(60, 0, "RUB"), PAYMENT_ID);

    var captor = ArgumentCaptor.forClass(DonatonData.class);
    verify(repository).update(captor.capture());
    assertEquals(EXTENDED_END_DATE, captor.getValue().endDate());
  }

  @Test
  public void shouldDoNothingWhenDisabled() {
    var donaton = new Donaton(
      data(Map.of("RUB", BigDecimal.valueOf(10)), false),
      repository,
      linkRepository,
      commandSender
    );

    donaton.handleChange(new Amount(60, 0, "RUB"), PAYMENT_ID);

    verify(repository, never()).update(any());
    verify(linkRepository, never()).save(any());
    verify(commandSender, never()).send(any());
  }

  @Test
  public void shouldDoNothingWhenCurrencyHasNoRate() {
    var donaton = enabledDonaton();

    donaton.handleChange(new Amount(60, 0, "USD"), PAYMENT_ID);

    verify(repository, never()).update(any());
    verify(linkRepository, never()).save(any());
    verify(commandSender, never()).send(any());
  }

  @Test
  public void shouldPersistLinkWithBeforeAndAfterDates() {
    var donaton = enabledDonaton();

    donaton.handleChange(new Amount(60, 0, "RUB"), PAYMENT_ID);

    var captor = ArgumentCaptor.forClass(DonatonLink.class);
    verify(linkRepository).save(captor.capture());
    var link = captor.getValue();
    assertEquals(DONATON_ID, link.donatonId());
    assertEquals(PAYMENT_ID, link.originId());
    assertEquals("payment", link.source());
    assertEquals(END_DATE, link.before());
    assertEquals(EXTENDED_END_DATE, link.after());
  }

  @Test
  public void shouldSendWidgetUpdateCommandWithExtendedTimerEnd() {
    var donaton = enabledDonaton();

    donaton.handleChange(new Amount(60, 0, "RUB"), PAYMENT_ID);

    var captor = ArgumentCaptor.forClass(
      WidgetCommandSender.WidgetUpdateCommand.class
    );
    verify(commandSender).send(captor.capture());
    var command = captor.getValue();
    assertEquals(DONATON_ID, command.id());
    var timerEnd = command.patch().getProperty("timer-end");
    assertTrue(timerEnd.isPresent());
    assertEquals(
      Map.of("timestamp", "2022-01-01T00:10:00Z"),
      timerEnd.get().value()
    );
  }

  // --- handlePayment ---

  @Test
  public void shouldExtendEndDateWhenHandlingPayment() {
    var donaton = enabledDonaton();
    var payment = Instancio.of(PaymentEvent.class)
      .set(field(PaymentEvent::id), PAYMENT_ID)
      .set(field(PaymentEvent::amount), new Amount(60, 0, "RUB"))
      .create();

    donaton.handlePayment(payment);

    var captor = ArgumentCaptor.forClass(DonatonLink.class);
    verify(linkRepository).save(captor.capture());
    assertEquals(PAYMENT_ID, captor.getValue().originId());
  }

  @SuppressWarnings("NullAway")
  @Disabled(
    "Known gap W2: handlePayment NPEs on a null event; enable when Phase 1 fixes it"
  )
  @Test
  public void shouldIgnoreNullPayment() {
    var donaton = enabledDonaton();

    donaton.handlePayment(null);

    verify(repository, never()).update(any());
  }

  // --- update ---

  @Test
  public void shouldSetEndDateFromTimerEndProperty() {
    var donaton = enabledDonaton();
    var widget = new Widget.WidgetConfig(
      List.of(
        new Widget.WidgetProperty(
          "timer-end",
          "",
          "",
          Map.of("timestamp", "2022-06-01T12:00:00Z")
        )
      )
    );

    donaton.update(widget);

    var captor = ArgumentCaptor.forClass(DonatonData.class);
    verify(repository).update(captor.capture());
    assertEquals(
      Instant.parse("2022-06-01T12:00:00Z"),
      captor.getValue().endDate()
    );
  }

  @Test
  public void shouldComputeRateForMinutes() {
    assertEquals(new BigDecimal("2.00000"), rateFor("MIN", 30));
  }

  @Test
  public void shouldComputeRateForTenMinutes() {
    assertEquals(new BigDecimal("20.00000"), rateFor("10MIN", 30));
  }

  @Test
  public void shouldComputeRateForHours() {
    assertEquals(new BigDecimal("120.00000"), rateFor("HOUR", 30));
  }

  @Test
  public void shouldComputeRateForDays() {
    assertEquals(new BigDecimal("2880.00000"), rateFor("DAY", 30));
  }

  @Test
  public void shouldIgnorePricePropertyWithMissingAmount() {
    var donaton = new Donaton(
      data(Map.of(), true),
      repository,
      linkRepository,
      commandSender
    );

    donaton.update(
      new Widget.WidgetConfig(
        List.of(
          new Widget.WidgetProperty("price", "", "", Map.of("unit", "MIN"))
        )
      )
    );

    verify(repository).update(argThat(updated -> updated.secondsPerDonation().isEmpty()));
  }
}
