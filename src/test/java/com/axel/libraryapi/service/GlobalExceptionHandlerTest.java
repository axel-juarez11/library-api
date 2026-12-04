package com.axel.libraryapi.service;

import com.axel.libraryapi.controller.BookController;
import com.axel.libraryapi.exception.GlobalExceptionHandler;
import com.axel.libraryapi.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private BookService bookService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp(){
        bookService = mock(BookService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new BookController(bookService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void notFound_returns404WithApiErrorBody() throws Exception{
        when(bookService.findById(99L))
                .thenThrow(new ResourceNotFoundException("Libro no encontrado con id 99"));

        mockMvc.perform(get("/api/books/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Libro no encontrado con id 99"))
                .andExpect(jsonPath("$.path").value("/api/books/99"));
    }

    @Test
    void invalidBody_returns400WithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/books")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"author\":\"X\",\"isbn\":\"123\",\"totalCopies\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.isbn").exists())
                .andExpect(jsonPath("$.fieldErrors.totalCopies").exists());
    }

    @Test
    void unexpectedError_returns500WithoutLeakingDetails() throws Exception {
        when(bookService.findById(1L)).thenThrow(new RuntimeException("secreto interno"));

        mockMvc.perform(get("/api/books/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Ocurrió un error interno"));
    }
}
