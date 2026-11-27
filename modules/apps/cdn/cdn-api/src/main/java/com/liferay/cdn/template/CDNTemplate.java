/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.cdn.template;

import java.util.Locale;

/**
 * @author Gianmarco Brunialti Masera
 */
public interface CDNTemplate {

	public String getCDNCacheControlHeaderName();

	public int getCacheTagHeaderMaxBytes();

	public String getCacheTagHeaderName();

	public String getCacheTagHeaderSeparator();

	public String getDescription(Locale locale);

	public String getDocumentationURL();

	public String getEndpoint();

	public String getKey();

	public int getMaxTagsPerRequest();

	public int getMaxURLsPerRequest();

	public String getName(Locale locale);

	public CDNHTTPRequestTemplate getPurgeAllCDNHTTPRequestTemplate();

	public String getSoftPurgeHeader();

	public CDNHTTPRequestTemplate getTagPurgeCDNHTTPRequestTemplate();

	public CDNHTTPRequestTemplate getURLPurgeCDNHTTPRequestTemplate();

	public boolean isURLPurgePerURL();

}