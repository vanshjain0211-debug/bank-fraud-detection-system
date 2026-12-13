public class TestSuite {
    public static void main(String[] args) {
        System.out.println("=================================================");
        System.out.println("  BANKING & FRAUD DETECTION - AUTOMATED TESTS    ");
        System.out.println("=================================================");

        DomainAndValidationTest.runAll();
        FraudEngineTest.runAll();
        BankEndToEndTest.runAll();

        int passed = TestAssertions.getPassed();
        int failed = TestAssertions.getFailed();
        System.out.println("\n-------------------------------------------------");
        System.out.printf("Test Summary: %d passed, %d failed, %d total%n", passed, failed, passed + failed);
        System.out.println("-------------------------------------------------");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
