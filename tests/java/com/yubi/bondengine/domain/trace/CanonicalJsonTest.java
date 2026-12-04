package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Canonical JSON serialisation and parsing invariants (INV-15, Section 7.2).
 */
class CanonicalJsonTest {

    @Test
    void normalisesDecimalsKeysEscapesAndRejectsHostileJson() {
        assertThat(JsonValue.normaliseDecimal(new BigDecimal("1.000"))).isEqualTo("1");
        assertThat(JsonValue.normaliseDecimal(new BigDecimal("-0.00"))).isEqualTo("0");
        assertThat(JsonValue.normaliseDecimal(new BigDecimal("1E+3"))).isEqualTo("1000");

        JsonValue a = CanonicalJsonParser.parse("{ \"b\": 1.0, \"a\": \"0.1\", \"url\": \"a/b\", \"txt\": \"hi\\n\\\"x\\\\\" }");
        JsonValue b = CanonicalJsonParser.parse("{\"a\":0.100,\"txt\":\"hi\\n\\\"x\\\\\",\"url\":\"a/b\",\"b\":\"1\"}");
        assertThat(CanonicalJson.write(a)).isEqualTo(CanonicalJson.write(b));
        assertThat(CanonicalJson.write(a)).contains("\"url\":\"a/b\"").contains("\\u000a");
        assertThat(CanonicalJson.write(a)).doesNotContain(" ");

        assertThatThrownBy(() -> CanonicalJsonParser.parse("{\"a\":1,\"a\":2}"))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThatThrownBy(() -> CanonicalJsonParser.parse("{\"a\":NaN}"))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> CanonicalJsonParser.parse("{\"a\":Infinity}"))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> CanonicalJsonParser.parse("{\"a\":01}"))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> CanonicalJsonParser.parse("{\"a\":1} trailing"))
                .isInstanceOf(DomainException.class);

        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 70; i++) {
            deep.append("{\"a\":");
        }
        deep.append("1");
        for (int i = 0; i < 70; i++) {
            deep.append("}");
        }
        assertThatThrownBy(() -> CanonicalJsonParser.parse(deep.toString()))
                .isInstanceOf(DomainException.class);

        // Escapes, unicode, arrays, empty objects/arrays, negative decimals, scientific notation
        JsonValue rich = CanonicalJsonParser.parse(
                "{\"arr\":[],\"empty\":{},\"neg\":-12.50,\"sci\":1e-3,\"u\":\"\\u0041\\b\\f\\r\\t\\/\",\"ctrl\":\"\\u0007\"}");
        assertThat(CanonicalJson.write(rich))
                .contains("\"neg\":\"-12.5\"")
                .contains("\"sci\":\"0.001\"")
                .contains("\"u\":\"A\\u0008\\u000c\\u000d\\u0009/\"")
                .contains("\\u0007");

        // Invalid syntax/escape/number cases
        for (String bad : new String[]{
                "", "{1:2}", "{\"a\"}", "{\"a\":1", "[1,", "\"unterminated",
                "\"bad\\x\"", "\"bad\\u12\"", "\"bad\\uZZZZ\"", "\"raw\nctrl\"",
                "{\"a\":-}", "{\"a\":1.}", "{\"a\":1e}", "{\"a\":tru}", "{\"a\":fals}", "{\"a\":nul}"}) {
            assertThatThrownBy(() -> CanonicalJsonParser.parse(bad))
                    .isInstanceOf(DomainException.class);
        }
        assertThatThrownBy(() -> CanonicalJsonParser.parse(null))
                .isInstanceOf(DomainException.class);

        // JsonDiff array/key/type branches
        JsonValue left = CanonicalJsonParser.parse("{\"a\":[1,2],\"b\":1}");
        JsonValue rightLen = CanonicalJsonParser.parse("{\"a\":[1],\"b\":1}");
        JsonValue rightElem = CanonicalJsonParser.parse("{\"a\":[1,3],\"b\":1}");
        JsonValue rightExtraKey = CanonicalJsonParser.parse("{\"a\":[1,2],\"b\":1,\"c\":3}");
        JsonValue rightMissingKey = CanonicalJsonParser.parse("{\"a\":[1,2]}");
        JsonValue rightType = CanonicalJsonParser.parse("{\"a\":[1,2],\"b\":\"1\"}");
        assertThat(JsonDiff.firstDiffPath(left, left)).isNull();
        assertThat(JsonDiff.firstDiffPath(left, rightLen)).isEqualTo("$.a[1]");
        assertThat(JsonDiff.firstDiffPath(left, rightElem)).isEqualTo("$.a[1]");
        assertThat(JsonDiff.firstDiffPath(left, rightExtraKey)).isEqualTo("$.c");
        assertThat(JsonDiff.firstDiffPath(left, rightMissingKey)).isEqualTo("$.b");
        assertThat(JsonDiff.firstDiffPath(left, rightType)).isEqualTo("$.b");
    }

    @Property(tries = 500)
    void keyOrderWhitespaceAndDecimalScaleDoNotChangeCanonicalForm(
            @ForAll("scales") String scaledOne,
            @ForAll("spaces") String ws) {
        String s1 = "{" + ws + "\"z\"" + ws + ":" + ws + scaledOne + ","
                + ws + "\"a\":true,\"m\":null}";
        String s2 = "{\"a\":true,\"z\":1.0}";

        String c1 = CanonicalJson.write(CanonicalJsonParser.parse(s1));
        String c2 = CanonicalJson.write(CanonicalJsonParser.parse(s2));
        assertThat(c1).isEqualTo(c2);
        assertThat(Sha256.hex(c1)).isEqualTo(Sha256.hex(c2));
    }

    @Provide
    Arbitrary<String> scales() {
        return Arbitraries.of("1.0", "1.0000", "1e0", "\"1\"");
    }

    @Provide
    Arbitrary<String> spaces() {
        return Arbitraries.of("", " ", "  \n\t ");
    }
}
