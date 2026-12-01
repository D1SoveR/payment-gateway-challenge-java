package com.checkout.payment.gateway.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.checkout.payment.gateway.bank.BankClient;
import com.checkout.payment.gateway.bank.BankResult;
import com.checkout.payment.gateway.config.GatewayProperties;
import com.checkout.payment.gateway.exception.ApiException;
import com.checkout.payment.gateway.exception.ErrorCode;
import com.checkout.payment.gateway.hashing.RequestHasher;
import com.checkout.payment.gateway.model.BankPaymentRequest;
import com.checkout.payment.gateway.model.PaymentRecord;
import com.checkout.payment.gateway.model.PaymentRequest;
import com.checkout.payment.gateway.model.PaymentResponse;
import com.checkout.payment.gateway.model.PaymentStatus;
import com.checkout.payment.gateway.repository.PaymentRepository;
import com.checkout.payment.gateway.support.InMemoryPaymentRepository;
import com.checkout.payment.gateway.support.TestPayments;
import com.checkout.payment.gateway.validator.PaymentRequestValidator;
import io.opentelemetry.api.OpenTelemetry;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("Unit")
class PaymentServiceTest {

  private static final String KEY = "idempotency-key-1";
  private static final String SALT = "test-salt";

  private Clock clock;
  private PaymentRequestValidator validator;
  private RequestHasher hasher;
  private InMemoryPaymentRepository repository;
  private RecordingBankClient bank;
  private PaymentService service;

  @BeforeEach
  void setUp() {
    GatewayProperties properties = new GatewayProperties();
    properties.setHashSalt(SALT);
    properties.setCurrencies(new ArrayList<>(List.of("GBP", "USD", "EUR")));

    clock = TestPayments.fixedClock();
    validator = new PaymentRequestValidator(properties, clock);
    hasher = new RequestHasher(properties);
    repository = new InMemoryPaymentRepository();
    bank = new RecordingBankClient(repository);
    service = newService(repository, bank);
  }

  private PaymentService newService(PaymentRepository paymentRepository, BankClient bankClient) {
    return new PaymentService(validator, hasher, paymentRepository, bankClient, clock, OpenTelemetry.noop());
  }

  // --- create: final outcomes -------------------------------------------------

  @Test
  void newAuthorizedPaymentInsertsPendingRowBeforeBankCallAndFinalizes() {
    PaymentRequest request = TestPayments.validRequest();

    PaymentCreationResult result = service.create(request, KEY);

    assertThat(result.replay()).isFalse();
    assertThat(result.response().status()).isEqualTo(PaymentStatus.Authorized);
    assertThat(result.response().lastFourCardDigits()).isEqualTo(request.getCardSuffix());
    assertThat(result.response().expiryMonth()).isEqualTo(request.getExpiryMonth());
    assertThat(result.response().expiryYear()).isEqualTo(request.getExpiryYear());
    assertThat(result.response().currency()).isEqualTo(request.getCurrency());
    assertThat(result.response().amount()).isEqualTo(request.getAmount());

    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isEqualTo(1);
    assertThat(bank.calls()).isEqualTo(1);
    assertThat(bank.pendingRowsAtSend()).isEqualTo(1);

    PaymentRecord stored = repository.findById(result.response().id()).orElseThrow();
    assertThat(stored.status()).isEqualTo(PaymentStatus.Authorized);
    assertThat(stored.idempotencyKey()).isEqualTo(KEY);
    assertThat(stored.requestHash()).isEqualTo(hasher.hash(request));
    assertThat(stored.requestedAt()).isEqualTo(clock.instant());

    BankPaymentRequest sent = bank.lastRequest();
    assertThat(sent.cardNumber()).isEqualTo(request.getCardNumber());
    assertThat(sent.cvv()).isEqualTo(request.getCvv());
    assertThat(sent.expiryDate()).isEqualTo("12/2027");
    assertThat(sent.currency()).isEqualTo("GBP");
    assertThat(sent.amount()).isEqualTo(request.getAmount());
  }

  @Test
  void newDeclinedPaymentPersistsDeclinedStatus() {
    PaymentRequest request = TestPayments.validRequest(TestPayments.cardNumberEndingWith(2));
    bank.respondWith(BankResult.declined());

    PaymentCreationResult result = service.create(request, KEY);

    assertThat(result.replay()).isFalse();
    assertThat(result.response().status()).isEqualTo(PaymentStatus.Declined);
    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isEqualTo(1);
    assertThat(bank.calls()).isEqualTo(1);
    assertThat(bank.pendingRowsAtSend()).isEqualTo(1);
    assertThat(repository.findById(result.response().id()).orElseThrow().status())
        .isEqualTo(PaymentStatus.Declined);
  }

  @Test
  void expiryMonthIsZeroPaddedInTheBankRequest() {
    PaymentRequest request = TestPayments.validRequest(
        TestPayments.cardNumberEndingWith(1), 4, 2027, "GBP", 100, TestPayments.cvv());

    service.create(request, KEY);

    assertThat(bank.lastRequest().expiryDate()).isEqualTo("04/2027");
  }

  @Test
  void bankUnavailableLeavesTheRowPendingAndThrows() {
    bank.respondWith(BankResult.unavailable());

    assertThatThrownBy(() -> service.create(TestPayments.validRequest(), KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.BANK_UNAVAILABLE));

    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isZero();
    assertThat(bank.calls()).isEqualTo(1);
    assertThat(repository.findAll()).singleElement()
        .satisfies(record -> assertThat(record.isPending()).isTrue());
  }

  @Test
  void bankErrorLeavesTheRowPendingAndThrows() {
    bank.respondWith(BankResult.error());

    assertThatThrownBy(() -> service.create(TestPayments.validRequest(), KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.BANK_ERROR));

    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isZero();
    assertThat(bank.calls()).isEqualTo(1);
    assertThat(repository.findAll()).singleElement()
        .satisfies(record -> assertThat(record.isPending()).isTrue());
  }

  // --- create: idempotent replay and conflict --------------------------------

  @Test
  void identicalRetryReplaysWithoutInsertingOrCallingTheBankAgain() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentCreationResult first = service.create(request, KEY);

    PaymentRequest retry = copyOf(request);
    PaymentCreationResult second = service.create(retry, KEY);

    assertThat(second.replay()).isTrue();
    assertThat(second.response()).isEqualTo(first.response());
    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isEqualTo(1);
    assertThat(bank.calls()).isEqualTo(1);
    assertThat(repository.findAll()).hasSize(1);
  }

  @Test
  void changedAmountConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setAmount(request.getAmount() + 1));
  }

  @Test
  void changedCardNumberConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setCardNumber(TestPayments.cardNumberEndingWith(3)));
  }

  @Test
  void changedExpiryMonthConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setExpiryMonth(request.getExpiryMonth() == 12 ? 11 : 12));
  }

  @Test
  void changedExpiryYearConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setExpiryYear(request.getExpiryYear() + 1));
  }

  @Test
  void changedCvvConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setCvv(differentCvv(request.getCvv())));
  }

  @Test
  void changedCurrencyConflictsAndLeavesTheOriginalRowUntouched() {
    assertConflictChanging(request -> request.setCurrency("USD"));
  }

  @Test
  void sameKeyAndHashOnPendingRowIsInProgress() {
    PaymentRequest request = TestPayments.validRequest();
    repository.insertPending(record(request, KEY, hasher.hash(request), null));

    assertThatThrownBy(() -> service.create(request, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.PAYMENT_IN_PROGRESS));

    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isZero();
    assertThat(bank.calls()).isZero();
    assertThat(repository.findAll()).singleElement()
        .satisfies(record -> assertThat(record.isPending()).isTrue());
  }

  // --- create: validation ----------------------------------------------------

  @Test
  void invalidIdempotencyKeyTouchesNeitherRepositoryNorBank() {
    PaymentRequest request = TestPayments.validRequest();

    assertThatThrownBy(() -> service.create(request, "not a valid key"))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.INVALID_IDEMPOTENCY_KEY));

    assertNothingPersistedOrSent();
  }

  @Test
  void invalidFieldTouchesNeitherRepositoryNorBank() {
    PaymentRequest request = TestPayments.validRequest();
    request.setExpiryMonth(13);

    assertThatThrownBy(() -> service.create(request, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));

    assertNothingPersistedOrSent();
  }

  // --- create: duplicate-key insert race -------------------------------------

  @Test
  void duplicateInsertRaceResolvesToReplay() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentRecord racing = record(request, KEY, hasher.hash(request), PaymentStatus.Authorized);
    RaceRepository race = new RaceRepository(racing);
    RecordingBankClient raceBank = new RecordingBankClient(race);
    PaymentService raceService = newService(race, raceBank);

    PaymentCreationResult result = raceService.create(request, KEY);

    assertThat(result.replay()).isTrue();
    assertThat(result.response().id()).isEqualTo(racing.id());
    assertThat(result.response().status()).isEqualTo(PaymentStatus.Authorized);
    assertThat(raceBank.calls()).isZero();
    assertThat(race.insertCalls()).isEqualTo(2);
    assertThat(race.findAll()).singleElement()
        .satisfies(record -> assertThat(record.status()).isEqualTo(PaymentStatus.Authorized));
  }

  @Test
  void duplicateInsertRaceResolvesToInProgress() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentRecord racing = record(request, KEY, hasher.hash(request), null);
    RaceRepository race = new RaceRepository(racing);
    RecordingBankClient raceBank = new RecordingBankClient(race);
    PaymentService raceService = newService(race, raceBank);

    assertThatThrownBy(() -> raceService.create(request, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.PAYMENT_IN_PROGRESS));

    assertThat(raceBank.calls()).isZero();
    assertThat(race.insertCalls()).isEqualTo(2);
    assertThat(race.findAll()).singleElement()
        .satisfies(record -> assertThat(record.isPending()).isTrue());
  }

  @Test
  void duplicateInsertRaceResolvesToConflict() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentRecord racing = record(request, KEY, "b".repeat(64), PaymentStatus.Authorized);
    RaceRepository race = new RaceRepository(racing);
    RecordingBankClient raceBank = new RecordingBankClient(race);
    PaymentService raceService = newService(race, raceBank);

    assertThatThrownBy(() -> raceService.create(request, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));

    assertThat(raceBank.calls()).isZero();
    assertThat(race.insertCalls()).isEqualTo(2);
    assertThat(race.findAll()).singleElement()
        .satisfies(record -> assertThat(record.requestHash()).isEqualTo("b".repeat(64)));
  }

  @Test
  void duplicateInsertRaceWithNoStoredRowIsInternalError() {
    repository.failNextInsertWithDuplicateKey();

    assertThatThrownBy(() -> service.create(TestPayments.validRequest(), KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.INTERNAL_ERROR));

    assertThat(bank.calls()).isZero();
    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.findAll()).isEmpty();
  }

  // --- create: guarded status update -----------------------------------------

  @Test
  void statusUpdateLosingToAFinalRowAnswersFromStorage() {
    PaymentRequest request = TestPayments.validRequest();
    CompetingUpdateRepository competing = new CompetingUpdateRepository(PaymentStatus.Declined);
    RecordingBankClient competingBank = new RecordingBankClient(competing);
    competingBank.respondWith(BankResult.authorized("0bb07405-6d44-4b50-a14f-7ae0beff13ad"));
    PaymentService competingService = newService(competing, competingBank);

    PaymentCreationResult result = competingService.create(request, KEY);

    assertThat(result.replay()).isFalse();
    assertThat(result.response().status()).isEqualTo(PaymentStatus.Declined);
    assertThat(competingBank.calls()).isEqualTo(1);
    assertThat(competing.findAll()).singleElement()
        .satisfies(record -> assertThat(record.status()).isEqualTo(PaymentStatus.Declined));
  }

  @Test
  void statusUpdateLosingToAStillPendingRowIsInternalError() {
    PaymentRequest request = TestPayments.validRequest();
    NoUpdateRepository noUpdate = new NoUpdateRepository();
    RecordingBankClient noUpdateBank = new RecordingBankClient(noUpdate);
    noUpdateBank.respondWith(BankResult.authorized("0bb07405-6d44-4b50-a14f-7ae0beff13ad"));
    PaymentService noUpdateService = newService(noUpdate, noUpdateBank);

    assertThatThrownBy(() -> noUpdateService.create(request, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.INTERNAL_ERROR));

    assertThat(noUpdateBank.calls()).isEqualTo(1);
    assertThat(noUpdate.findAll()).singleElement()
        .satisfies(record -> assertThat(record.isPending()).isTrue());
  }

  // --- get -------------------------------------------------------------------

  @Test
  void getReturnsTheStoredFinalPayment() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentRecord stored = record(request, KEY, hasher.hash(request), null);
    repository.insertPending(stored);
    repository.updateStatus(stored.id(), PaymentStatus.Authorized);

    PaymentResponse response = service.get(stored.id());

    assertThat(response.id()).isEqualTo(stored.id());
    assertThat(response.status()).isEqualTo(PaymentStatus.Authorized);
    assertThat(response.lastFourCardDigits()).isEqualTo(request.getCardSuffix());
    assertThat(response.expiryMonth()).isEqualTo(request.getExpiryMonth());
    assertThat(response.expiryYear()).isEqualTo(request.getExpiryYear());
    assertThat(response.currency()).isEqualTo(request.getCurrency());
    assertThat(response.amount()).isEqualTo(request.getAmount());
  }

  @Test
  void getOfAnUnknownIdIsNotFound() {
    assertThatThrownBy(() -> service.get(UUID.randomUUID()))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.PAYMENT_NOT_FOUND));
  }

  @Test
  void getOfAPendingPaymentIsInProgress() {
    PaymentRequest request = TestPayments.validRequest();
    PaymentRecord stored = record(request, KEY, hasher.hash(request), null);
    repository.insertPending(stored);

    assertThatThrownBy(() -> service.get(stored.id()))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode()).isEqualTo(ErrorCode.PAYMENT_IN_PROGRESS));
  }

  // --- helpers ---------------------------------------------------------------

  private void assertConflictChanging(java.util.function.Consumer<PaymentRequest> change) {
    PaymentRequest original = TestPayments.validRequest();
    service.create(original, KEY);
    PaymentRecord before = repository.findAll().get(0);

    PaymentRequest retry = copyOf(original);
    change.accept(retry);

    assertThatThrownBy(() -> service.create(retry, KEY))
        .isInstanceOfSatisfying(ApiException.class,
            exception -> assertThat(exception.getCode())
                .isEqualTo(ErrorCode.IDEMPOTENCY_KEY_CONFLICT));

    assertThat(bank.calls()).isEqualTo(1);
    assertThat(repository.insertCalls()).isEqualTo(1);
    assertThat(repository.updateCalls()).isEqualTo(1);
    assertThat(repository.findAll()).containsExactly(before);
  }

  private void assertNothingPersistedOrSent() {
    assertThat(repository.insertCalls()).isZero();
    assertThat(repository.updateCalls()).isZero();
    assertThat(repository.findByKeyCalls()).isZero();
    assertThat(repository.findAll()).isEmpty();
    assertThat(bank.calls()).isZero();
  }

  private PaymentRecord record(
      PaymentRequest request, String key, String hash, PaymentStatus status) {
    return new PaymentRecord(
        UUID.randomUUID(),
        key,
        hash,
        clock.instant(),
        status,
        request.getCardSuffix(),
        request.getExpiryMonth(),
        request.getExpiryYear(),
        request.getCurrency(),
        request.getAmount());
  }

  private static PaymentRequest copyOf(PaymentRequest request) {
    return TestPayments.validRequest(
        request.getCardNumber(),
        request.getExpiryMonth(),
        request.getExpiryYear(),
        request.getCurrency(),
        request.getAmount(),
        request.getCvv());
  }

  private static String differentCvv(String cvv) {
    char last = cvv.charAt(cvv.length() - 1);
    char replacement = last == '9' ? '0' : (char) (last + 1);
    return cvv.substring(0, cvv.length() - 1) + replacement;
  }

  /** Records calls, captures the request, and observes pending rows at send time. */
  private static final class RecordingBankClient implements BankClient {

    private final InMemoryPaymentRepository repository;
    private final List<BankPaymentRequest> requests = new ArrayList<>();
    private BankResult result = BankResult.authorized("0bb07405-6d44-4b50-a14f-7ae0beff13ad");
    private int pendingRowsAtSend;

    RecordingBankClient(InMemoryPaymentRepository repository) {
      this.repository = repository;
    }

    void respondWith(BankResult result) {
      this.result = result;
    }

    @Override
    public BankResult send(BankPaymentRequest request) {
      requests.add(request);
      pendingRowsAtSend = (int) repository.findAll().stream()
          .filter(PaymentRecord::isPending)
          .count();
      return result;
    }

    int calls() {
      return requests.size();
    }

    BankPaymentRequest lastRequest() {
      return requests.get(requests.size() - 1);
    }

    int pendingRowsAtSend() {
      return pendingRowsAtSend;
    }
  }

  /** Seeds a competing row during the first key lookup, then makes the next insert fail. */
  private static final class RaceRepository extends InMemoryPaymentRepository {

    private final PaymentRecord racingRow;
    private boolean armed = true;

    RaceRepository(PaymentRecord racingRow) {
      this.racingRow = racingRow;
    }

    @Override
    public Optional<PaymentRecord> findByIdempotencyKey(String idempotencyKey) {
      Optional<PaymentRecord> found = super.findByIdempotencyKey(idempotencyKey);
      if (armed) {
        armed = false;
        PaymentRecord pending = new PaymentRecord(
            racingRow.id(),
            racingRow.idempotencyKey(),
            racingRow.requestHash(),
            racingRow.requestedAt(),
            null,
            racingRow.cardSuffix(),
            racingRow.expiryMonth(),
            racingRow.expiryYear(),
            racingRow.currency(),
            racingRow.amount());
        super.insertPending(pending);
        if (!racingRow.isPending()) {
          super.updateStatus(racingRow.id(), racingRow.status());
        }
        failNextInsertWithDuplicateKey();
      }
      return found;
    }
  }

  /** Simulates another writer finalising the row first, so the guarded update reports no change. */
  private static final class CompetingUpdateRepository extends InMemoryPaymentRepository {

    private final PaymentStatus competingStatus;

    CompetingUpdateRepository(PaymentStatus competingStatus) {
      this.competingStatus = competingStatus;
    }

    @Override
    public boolean updateStatus(UUID id, PaymentStatus status) {
      super.updateStatus(id, competingStatus);
      return false;
    }
  }

  /** Simulates a guarded update that changes nothing, leaving the row pending. */
  private static final class NoUpdateRepository extends InMemoryPaymentRepository {

    @Override
    public boolean updateStatus(UUID id, PaymentStatus status) {
      return false;
    }
  }
}
