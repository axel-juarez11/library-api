package com.axel.libraryapi.service;

import com.axel.libraryapi.dto.FineResponse;
import com.axel.libraryapi.dto.PageResponse;
import com.axel.libraryapi.entity.Book;
import com.axel.libraryapi.entity.Fine;
import com.axel.libraryapi.entity.Loan;
import com.axel.libraryapi.entity.Member;
import com.axel.libraryapi.exception.BusinessRuleException;
import com.axel.libraryapi.exception.ResourceNotFoundException;
import com.axel.libraryapi.repository.FineRepository;
import com.axel.libraryapi.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class FineServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 6);
    private static final ZoneId ZONE = ZoneId.of("America/Mexico_City");

    @Mock private FineRepository fineRepository;
    @Mock private MemberRepository memberRepository;

    @Spy private Clock clock = Clock.fixed(TODAY.atTime(12, 0).atZone(ZONE).toInstant(), ZONE);

    @InjectMocks private FineService fineService;

    private Book book;
    private Member member;

    @BeforeEach
    void setUp(){
        ReflectionTestUtils.setField(fineService, "finePerDay", new BigDecimal("5.00"));

        book = Book.builder().id(1L).title("Clean Code").totalCopies(3).availableCopies(3).build();
        member = Member.builder().id(1L).name("Ana").email("ana@mail.com").active(true).build();
    }

    private Loan overdueLoan(){
        return Loan.builder().id(10L).book(book).member(member)
                .loanDate(TODAY.minusDays(10))
                .dueDate(TODAY.minusDays(3))
                .returnedAt(TODAY).build();
    }

    // createFineIfOverdue
    @Test
    void createFineIfOverdue_loanOverdue_savesFineWithCorrectAmount(){
        Loan loan = overdueLoan();

        fineService.createFineIfOverdue(loan);

        ArgumentCaptor<Fine> captor = ArgumentCaptor.forClass(Fine.class);
        verify(fineRepository).save(captor.capture());
        Fine saved = captor.getValue();

        assertThat(saved.getAmount()).isEqualByComparingTo(new BigDecimal("15.00"));
        assertThat(saved.isPaid()).isFalse();
        assertThat(saved.getCreatedAt()).isEqualTo(TODAY);
        assertThat(saved.getLoan()).isSameAs(loan);
    }

    @Test
    void createFineIfOverdue_returnedOnTime_doesNotSave(){
        Loan loan = Loan.builder().id(10L).book(book).member(member)
                .loanDate(TODAY.minusDays(2))
                .dueDate(TODAY.plusDays(5))
                .returnedAt(TODAY).build();

        fineService.createFineIfOverdue(loan);

        verify(fineRepository, never()).save(any());
    }

    // hasUnpaidFines
    @Test
    void hasUnpaidFines_delegatesToRepository(){
        when(fineRepository.existsByLoanMemberIdAndPaidFalse(1L)).thenReturn(true);

        assertThat(fineService.hasUnpaidFines(1L)).isTrue();
    }

    // findAll
    @Test
    void findAll_withoutFilter_returnsAll(){
        Pageable pageable = PageRequest.of(0, 20);
        Fine fine = Fine.builder().id(5L).loan(overdueLoan())
                .amount(new BigDecimal("15.00")).paid(false)
                .createdAt(TODAY).build();
        when(fineRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(fine), pageable, 1));

        PageResponse<FineResponse> result = fineService.findAll(null, pageable);

        assertThat(result.content()).hasSize(1);
        assertThat(result.content().get(0).daysOverdue()).isEqualTo(3);
        assertThat(result.totalElements()).isEqualTo(1);
        verify(fineRepository, never()).findByPaid(anyBoolean(), any(Pageable.class));
    }

    @Test
    void findAll_withPaidFilter_usesFindByPaid(){
        Pageable pageable = PageRequest.of(0, 20);
        when(fineRepository.findByPaid(true, pageable)).thenReturn(new PageImpl<>(List.of(), pageable, 0));

        PageResponse<FineResponse> result = fineService.findAll(true, pageable);

        assertThat(result.content()).isEmpty();
        verify(fineRepository, never()).findAll(any(Pageable.class));
    }

    // findByMember
    @Test
    void findByMember_success_returnsFines(){
        Pageable pageable = PageRequest.of(0, 20);
        Fine fine = Fine.builder().id(5L).loan(overdueLoan())
                .amount(new BigDecimal("15.00")).paid(false)
                .createdAt(TODAY).build();
        when(memberRepository.existsById(1L)).thenReturn(true);
        when(fineRepository.findByLoanMemberId(1L, pageable))
                .thenReturn(new PageImpl<>(List.of(fine), pageable, 1));

        PageResponse<FineResponse> result = fineService.findByMember(1L, pageable);

        assertThat(result.content()).hasSize(1);
        assertThat(result.totalElements()).isEqualTo(1);
    }

    @Test
    void findByMember_memberNotFound_throwsNotFound(){
        Pageable pageable = PageRequest.of(0, 20);
        when(memberRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> fineService.findByMember(99L, pageable))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");

        verify(fineRepository, never()).findByLoanMemberId(any(), any(Pageable.class));
    }

    // pay
    @Test
    void pay_success_marksPaid(){
        Fine fine = Fine.builder().id(5L).loan(overdueLoan())
                .amount(new BigDecimal("15.00")).paid(false)
                .createdAt(TODAY).build();
        when(fineRepository.findById(5L)).thenReturn(Optional.of(fine));

        FineResponse response = fineService.pay(5L);

        assertThat(response).isNotNull();
        assertThat(fine.isPaid()).isTrue();
        assertThat(fine.getPaidAt()).isEqualTo(TODAY);
    }

    @Test
    void pay_alreadyPaid_throwsBusinessRule(){
        Fine fine = Fine.builder().id(5L).loan(overdueLoan())
                .amount(new BigDecimal("15.00")).paid(true)
                .paidAt(TODAY.minusDays(1)).build();
        when(fineRepository.findById(5L)).thenReturn(Optional.of(fine));

        assertThatThrownBy(() -> fineService.pay(5L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("ya fue pagada");

        assertThat(fine.getPaidAt()).isEqualTo(TODAY.minusDays(1));
    }

    @Test
    void pay_notFound_throwsNotFound(){
        when(fineRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> fineService.pay(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }
}