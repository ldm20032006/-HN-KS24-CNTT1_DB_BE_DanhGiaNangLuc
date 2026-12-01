package vn.rikkei.cinemabox.payment;

import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class FakePaymentGateway implements PaymentGateway {

    public static final long HAN_MUC = 1_000_000L;

    @Override
    public String charge(Long customerId, long amount) {
        try {
            Thread.sleep(80);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (amount > HAN_MUC) {
            throw new PaymentFailedException("Giao dịch bị từ chối: số tiền " + amount + " vượt hạn mức " + HAN_MUC);
        }
        return "PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
