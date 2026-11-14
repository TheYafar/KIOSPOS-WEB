package com.kioskpos.web.tasa;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TasaBcvRepository extends JpaRepository<TasaBcv, LocalDate> {
    List<TasaBcv> findTop10ByOrderByFechaValorDesc();
}
