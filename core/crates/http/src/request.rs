use std::fmt;

use url::Url;

#[derive(Clone)]
enum Body {
    Form(Vec<(String, String)>),
    Json(String),
}

#[derive(Clone)]
pub struct HttpRequest {
    url: Option<Url>,
    headers: Vec<(String, String)>,
    body: Option<Body>,
    follows_redirects: bool,
}

impl HttpRequest {
    pub fn get(url: &str) -> Self {
        Self::new(url, None)
    }

    pub fn post_form(url: &str, form: &[(&str, &str)]) -> Self {
        let form = form
            .iter()
            .map(|&(key, value)| (key.into(), value.into()))
            .collect();
        Self::new(url, Some(Body::Form(form)))
    }

    pub fn post_json(url: &str, json: String) -> Self {
        Self::new(url, Some(Body::Json(json)))
    }

    fn new(url: &str, body: Option<Body>) -> Self {
        Self {
            url: Url::parse(url).ok(),
            headers: Vec::new(),
            body,
            follows_redirects: true,
        }
    }

    pub fn query(mut self, key: impl AsRef<str>, value: impl AsRef<str>) -> Self {
        if let Some(url) = &mut self.url {
            url.query_pairs_mut()
                .append_pair(key.as_ref(), value.as_ref());
        }
        self
    }

    pub fn header(mut self, key: impl Into<String>, value: impl Into<String>) -> Self {
        self.headers.push((key.into(), value.into()));
        self
    }

    pub fn no_redirects(mut self) -> Self {
        self.follows_redirects = false;
        self
    }

    pub fn method(&self) -> &str {
        if self.body.is_some() { "POST" } else { "GET" }
    }

    pub fn url(&self) -> Option<Url> {
        self.url.clone()
    }

    pub(crate) fn parsed_url(&self) -> Option<&Url> {
        self.url.as_ref()
    }

    pub fn header_value(&self, name: &str) -> Option<&str> {
        self.headers
            .iter()
            .find(|(key, _)| key.eq_ignore_ascii_case(name))
            .map(|(_, value)| value.as_str())
    }

    pub(crate) fn headers(&self) -> &[(String, String)] {
        &self.headers
    }

    pub fn form(&self) -> Option<&[(String, String)]> {
        match self.body.as_ref()? {
            Body::Form(form) => Some(form),
            Body::Json(_) => None,
        }
    }

    pub fn json_body(&self) -> Option<&str> {
        match self.body.as_ref()? {
            Body::Form(_) => None,
            Body::Json(json) => Some(json),
        }
    }

    pub fn follows_redirects(&self) -> bool {
        self.follows_redirects
    }
}

impl fmt::Debug for HttpRequest {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        let url = self.parsed_url().filter(|url| url.has_host());
        f.debug_struct("HttpRequest")
            .field("method", &self.method())
            .field("host", &url.and_then(Url::host_str))
            .field("path", &url.map(Url::path))
            .finish()
    }
}
