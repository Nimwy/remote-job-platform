package com.remotejobplatform.jobservice.mapper;

import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Component;

import com.remotejobplatform.jobservice.dto.CategoryResponse;
import com.remotejobplatform.jobservice.dto.JobListItemResponse;
import com.remotejobplatform.jobservice.entity.Job;
import com.remotejobplatform.jobservice.entity.JobTag;
import com.remotejobplatform.jobservice.entity.Tag;

@Component
public class JobMapper {

    public JobListItemResponse toListItem(Job job) {
        List<Tag> sortedTags = job.getJobTags().stream()
                .map(JobTag::getTag)
                .sorted(Comparator.comparing(Tag::getId))
                .toList();

        return new JobListItemResponse(
                job.getId(),
                job.getTitle(),
                job.getSlug(),
                job.getHrProfile().getCompanyName(),
                new CategoryResponse(
                        job.getCategory().getId(),
                        job.getCategory().getName(),
                        job.getCategory().getSlug()
                ),
                job.getJobType().getValue(),
                job.getLocation(),
                job.getTimezone(),
                job.getSalaryMin(),
                job.getSalaryMax(),
                job.getCurrency(),
                sortedTags.stream().map(Tag::getName).toList(),
                sortedTags.stream().map(Tag::getSlug).toList(),
                job.getCreatedAt()
        );
    }
}
