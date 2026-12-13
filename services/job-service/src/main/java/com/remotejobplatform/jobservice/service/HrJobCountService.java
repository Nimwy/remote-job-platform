package com.remotejobplatform.jobservice.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.remotejobplatform.jobservice.repository.JobRepository;

@Service
public class HrJobCountService {

    private final JobRepository jobRepository;

    public HrJobCountService(JobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> counts(List<Long> hrUserIds) {
        List<Long> distinct = hrUserIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<Long, Long> counts = new LinkedHashMap<>();
        for (Long id : distinct) {
            counts.put(id, 0L);
        }
        if (distinct.isEmpty()) {
            return counts;
        }

        for (Object[] row : jobRepository.countByHrUserIds(distinct)) {
            counts.put((Long) row[0], (Long) row[1]);
        }
        return counts;
    }
}
