package vulntool.engine;

/**
 * A library method that a vulnerability depends on.
 *
 * @param className as in bytecode, so with a $ before a nested class
 * @param name of the method, or &lt;init&gt; for a constructor
 */
record VulnerableMethod(String className, String name) implements Comparable<VulnerableMethod> {
    @Override
    public String toString() {
        return className + "." + name;
    }

    @Override
    public int compareTo(VulnerableMethod other) {
        return toString().compareTo(other.toString());
    }
}
