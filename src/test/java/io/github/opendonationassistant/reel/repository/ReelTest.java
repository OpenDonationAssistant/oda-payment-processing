package io.github.opendonationassistant.reel.repository;

import static org.instancio.Select.field;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.github.opendonationassistant.commons.Amount;
import io.github.opendonationassistant.events.history.HistoryFacade;
import io.github.opendonationassistant.events.history.event.ReelResultHistoryEvent;
import io.github.opendonationassistant.events.payments.PaymentEvent;
import io.github.opendonationassistant.events.widget.Widget;
import java.util.List;
import org.instancio.Instancio;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class ReelTest {

  HistoryFacade facade = mock(HistoryFacade.class);
  ReelDataRepository repository = mock(ReelDataRepository.class);
  ReelLinkRepository linkRepository = mock(ReelLinkRepository.class);

  private ReelData createReelData() {
    return new ReelData(
      "reelId",
      "testuser",
      "widgetId",
      new Amount(0, 0, "RUB"),
      new Amount(300, 0, "RUB"),
      new Amount(0, 0, "RUB"),
      List.of("item1"),
      true,
      false
    );
  }

  private final PaymentEvent testEvent = Instancio.of(PaymentEvent.class)
    .set(field(PaymentEvent::recipientId), "testuser")
    .set(field(PaymentEvent::amount), new Amount(300, 0, "RUB"))
    .create();

  @Test
  public void testSendingCommandWhenTriggerForEachPayment() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.handlePayment(testEvent);

    verify(linkRepository).save(
      argThat(link -> {
        return (
          "payment".equals(link.source()) &&
          "reelId".equals(link.reelId()) &&
          testEvent.id().equals(link.originId())
        );
      })
    );
  }

  @Test
  public void testSavingCorrectStateToDBWhenToggling() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);
    reel.toggle();
    verify(repository).update(createReelData().withEnabled(false));
  }

  @Test
  public void testDisabledReelDontSendTriggerCommand() {
    var reel = new Reel(
      createReelData().withEnabled(false),
      facade,
      repository,
      linkRepository
    );

    reel.handlePayment(testEvent);

    verify(linkRepository, org.mockito.Mockito.never()).save(any());
  }

  // --- handleTrigger (threshold boundary) ---

  @Test
  public void shouldSaveLinkWhenPaymentEqualsRequiredAmount() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.handleTrigger(new Amount(300, 0, "RUB"), "payment-id");

    verify(linkRepository).save(any());
  }

  @Test
  public void shouldSaveLinkWhenPaymentExceedsRequiredAmount() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.handleTrigger(new Amount(301, 0, "RUB"), "payment-id");

    verify(linkRepository).save(any());
  }

  @Test
  public void shouldNotSaveLinkWhenPaymentBelowRequiredAmount() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.handleTrigger(new Amount(299, 0, "RUB"), "payment-id");

    verify(linkRepository, never()).save(any());
  }

  @Test
  public void shouldStoreReelIdOriginIdAndSourceOnSavedLink() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.handleTrigger(new Amount(300, 0, "RUB"), "payment-id");

    verify(linkRepository)
      .save(
        argThat(link ->
          "reelId".equals(link.reelId()) &&
          "payment-id".equals(link.originId()) &&
          "payment".equals(link.source())
        )
      );
  }

  @Disabled(
    "Known gap W4: handleTrigger ignores enabled; enable when Phase 1 fixes it"
  )
  @Test
  public void shouldNotLinkTriggerForDisabledReel() {
    var reel = new Reel(
      createReelData().withEnabled(false),
      facade,
      repository,
      linkRepository
    );

    reel.handleTrigger(new Amount(300, 0, "RUB"), "payment-id");

    verify(linkRepository, never()).save(any());
  }

  // --- update (widget property mapping) ---

  @Test
  public void shouldUpdateItemsFromOptionListProperty() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    var updated = reel.update(
      widgetWith(
        new Widget.WidgetProperty("optionList", "", "", List.of("a", "b"))
      )
    );

    assertEquals(List.of("a", "b"), updated.data().items());
  }

  @Test
  public void shouldUpdateRequiredAmountFromProperty() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    var updated = reel.update(
      widgetWith(new Widget.WidgetProperty("requiredAmount", "", "", 500))
    );

    assertEquals(new Amount(500, 0, "RUB"), updated.data().requiredAmount());
  }

  @Test
  public void shouldUpdateStepAmountFromProperty() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    var updated = reel.update(
      widgetWith(new Widget.WidgetProperty("stepAmount", "", "", 50))
    );

    assertEquals(new Amount(50, 0, "RUB"), updated.data().stepAmount());
  }

  @Test
  public void shouldPreserveValuesForUnknownProperties() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    var updated = reel.update(
      widgetWith(new Widget.WidgetProperty("unknown", "", "", "value"))
    );

    assertEquals(createReelData(), updated.data());
  }

  @Test
  public void shouldIgnorePropertyWithNullValue() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    var updated = reel.update(
      widgetWith(new Widget.WidgetProperty("requiredAmount", "", "", null))
    );

    assertEquals(new Amount(300, 0, "RUB"), updated.data().requiredAmount());
  }

  @SuppressWarnings("NullAway")
  @Test
  public void shouldReturnSameInstanceWhenConfigHasNoProperties() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);
    var widget = new Widget(
      "widgetId",
      "reel",
      0,
      "testreel",
      true,
      "testuser",
      false,
      new Widget.WidgetConfig(null)
    );

    var updated = reel.update(widget);

    assertSame(reel, updated);
    verify(repository, never()).update(any());
  }

  @Test
  public void shouldPersistUpdatedDataOnUpdate() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.update(
      widgetWith(new Widget.WidgetProperty("requiredAmount", "", "", 500))
    );

    verify(repository)
      .update(createReelData().withRequiredAmount(new Amount(500, 0, "RUB")));
  }

  // --- run (emission guards) ---

  @Test
  public void shouldEmitResultEventWhenEnabledWithItems() {
    var reel = new Reel(createReelData(), facade, repository, linkRepository);

    reel.run("manual", "origin-id");

    var captor = ArgumentCaptor.forClass(ReelResultHistoryEvent.class);
    verify(facade).sendEvent(captor.capture());
    var event = captor.getValue();
    assertEquals("manual", event.source());
    assertEquals("origin-id", event.originId());
    assertEquals("testuser", event.recipientId());
    assertEquals("widgetId", event.widgetId());
    assertEquals("0", event.optionId());
    assertEquals("item1", event.title());
  }

  @Test
  public void shouldNotEmitResultEventWhenItemsEmpty() {
    var reel = new Reel(
      createReelData().withItems(List.of()),
      facade,
      repository,
      linkRepository
    );

    reel.run("manual", "origin-id");

    verify(facade, never()).sendEvent(any());
  }

  @Test
  public void shouldNotEmitResultEventWhenDisabled() {
    var reel = new Reel(
      createReelData().withEnabled(false),
      facade,
      repository,
      linkRepository
    );

    reel.run("manual", "origin-id");

    verify(facade, never()).sendEvent(any());
  }

  @SuppressWarnings("NullAway")
  @Disabled("Known gap W2: run() NPEs when items is null; enable when Phase 1 fixes it")
  @Test
  public void shouldNotEmitResultEventWhenItemsNull() {
    var reel = new Reel(
      createReelData().withItems(null),
      facade,
      repository,
      linkRepository
    );

    reel.run("manual", "origin-id");

    verify(facade, never()).sendEvent(any());
  }

  private Widget widgetWith(Widget.WidgetProperty... properties) {
    return new Widget(
      "widgetId",
      "reel",
      0,
      "testreel",
      true,
      "testuser",
      false,
      new Widget.WidgetConfig(List.of(properties))
    );
  }
}
