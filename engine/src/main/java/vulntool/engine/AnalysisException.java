package vulntool.engine;

/** The analysis could not produce a trustworthy report. The message is meant for the user. */
public class AnalysisException extends RuntimeException {
    public AnalysisException(String message) {
        super(message);
    }

    public AnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
