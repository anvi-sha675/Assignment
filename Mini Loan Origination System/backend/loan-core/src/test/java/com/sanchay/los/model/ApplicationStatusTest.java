package com.sanchay.los.model;

import com.sanchay.los.model.exception.InvalidStateTransitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static com.sanchay.los.model.ApplicationStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Table-driven over all 7 x 7 status pairs (scenario 6). */
class ApplicationStatusTest {
    private static final Map<ApplicationStatus, Set<ApplicationStatus>> EXPECTED = Map.of(
            DRAFT, EnumSet.of(UNDER_REVIEW, REJECTED),
            UNDER_REVIEW, EnumSet.of(APPROVED, REJECTED),
            APPROVED, EnumSet.of(DISBURSED, REJECTED),
            DISBURSED, EnumSet.of(CORE_BANKING_PUSH),
            CORE_BANKING_PUSH, EnumSet.of(EXIT),
            REJECTED, EnumSet.noneOf(ApplicationStatus.class),
            EXIT, EnumSet.noneOf(ApplicationStatus.class));

    static Stream<Arguments> allPairs() {
        return Stream.of(values()).flatMap(from -> Stream.of(values()).map(to -> Arguments.of(from, to)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("allPairs")
    void everyPairMatchesTheTable(ApplicationStatus from, ApplicationStatus to) {
        boolean allowed = EXPECTED.get(from).contains(to);
        String actor = (to == CORE_BANKING_PUSH || to == EXIT) ? SYSTEM_CORE_PUSH_ACTOR : "USER.X";
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
        if (allowed) {
            assertThatCode(() -> from.assertTransition(to, actor)).doesNotThrowAnyException();
        } else {
            assertThatThrownBy(() -> from.assertTransition(to, actor)).isInstanceOf(InvalidStateTransitionException.class);
        }
    }

    @Test
    void humansCannotDriveSystemStages() {
        assertThatThrownBy(() -> DISBURSED.assertTransition(CORE_BANKING_PUSH, "DO.KAVYA"))
                .isInstanceOf(InvalidStateTransitionException.class).hasMessageContaining("system-driven");
        assertThatThrownBy(() -> CORE_BANKING_PUSH.assertTransition(EXIT, "ADMIN"))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> DISBURSED.assertTransition(EXIT, SYSTEM_CORE_PUSH_ACTOR))
                .isInstanceOf(InvalidStateTransitionException.class);
    }

    @Test
    void terminalAndActiveSets() {
        assertThat(REJECTED.isTerminal()).isTrue();
        assertThat(EXIT.isTerminal()).isTrue();
        assertThat(activeStatuses()).containsExactlyInAnyOrder(DRAFT, UNDER_REVIEW, APPROVED);
        assertThat(APPROVED.label()).isEqualTo("Credit Approval");
        assertThatThrownBy(() -> REJECTED.assertTransition(DRAFT, "X")).hasMessageContaining("terminal");
    }
}
