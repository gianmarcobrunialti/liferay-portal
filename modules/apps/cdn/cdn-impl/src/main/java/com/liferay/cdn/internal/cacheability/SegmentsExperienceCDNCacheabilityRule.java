/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.internal.cacheability;

import com.liferay.cdn.cacheability.CDNCacheabilityRule;
import com.liferay.portal.kernel.model.Layout;
import com.liferay.segments.constants.SegmentsWebKeys;
import com.liferay.segments.service.SegmentsExperienceLocalService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * @author Gianmarco Brunialti Masera
 */
@Component(service = CDNCacheabilityRule.class)
public class SegmentsExperienceCDNCacheabilityRule
	implements CDNCacheabilityRule {

	@Override
	public boolean isShareable(
		HttpServletRequest httpServletRequest,
		HttpServletResponse httpServletResponse, Layout layout) {

		Object segmentsExperienceIds = httpServletRequest.getAttribute(
			SegmentsWebKeys.SEGMENTS_EXPERIENCE_IDS);

		if (segmentsExperienceIds == null) {
			return true;
		}

		int segmentsExperiencesCount =
			_segmentsExperienceLocalService.getSegmentsExperiencesCount(
				layout.getGroupId(), layout.getPlid());

		if (segmentsExperiencesCount > 1) {
			return false;
		}

		return true;
	}

	@Reference
	private SegmentsExperienceLocalService _segmentsExperienceLocalService;

}